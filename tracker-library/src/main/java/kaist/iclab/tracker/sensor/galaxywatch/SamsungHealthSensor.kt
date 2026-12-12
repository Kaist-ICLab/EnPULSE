package kaist.iclab.tracker.sensor.galaxywatch

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.vector.ImageVector
import com.samsung.android.service.health.tracking.HealthTracker
import com.samsung.android.service.health.tracking.data.DataPoint
import com.samsung.android.service.health.tracking.data.HealthTrackerType
import com.samsung.android.service.health.tracking.data.PpgType
import kaist.iclab.tracker.listener.SamsungHealthSensorInitializer
import kaist.iclab.tracker.permission.PermissionManager
import kaist.iclab.tracker.sensor.core.BaseSensor
import kaist.iclab.tracker.sensor.core.SensorConfig
import kaist.iclab.tracker.sensor.core.SensorEntity
import kaist.iclab.tracker.sensor.core.SensorState
import kaist.iclab.tracker.storage.core.StateStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/**
 * Common base for sensors backed by the Samsung Health Sensor SDK
 * (`com.samsung.android.service.health.tracking`), e.g. sensors running on the
 * Galaxy Watch through [SamsungHealthSensorInitializer].
 *
 * Takes care of acquiring the [HealthTracker], wiring its event listener, and
 * starting/stopping it gracefully on watches where the tracker type isn't
 * supported. Subclasses only need to describe how a single raw [DataPoint] maps
 * to their own data-point type ([mapDataPoint]) and how a batch of those becomes
 * their [SensorEntity] ([toEntity]).
 */
abstract class SamsungHealthSensor<C : SensorConfig, E : SensorEntity, D>(
    permissionManager: PermissionManager,
    configStorage: StateStorage<C>,
    private val stateStorage: StateStorage<SensorState>,
    protected val samsungHealthSensorInitializer: SamsungHealthSensorInitializer,
    configClass: KClass<C>,
    entityClass: KClass<E>,
    titleResId: Int,
    descriptionResId: Int,
    icon: ImageVector,
    private val trackerType: HealthTrackerType,
    private val ppgTypes: Set<PpgType>? = null,
    /**
     * Non-null when this tracker isn't guaranteed to be available on every watch
     * (e.g. only on newer generations). Once the tracking service connects, the
     * sensor is reported as [SensorState.FLAG.UNAVAILABLE] with this message if
     * the tracker turns out to be unsupported.
     */
    private val unavailableMessage: String? = null,
    /**
     * When non-null, [flush] is requested this often (ms) while the sensor runs. With the screen
     * off, the watch's sensor hub batches some trackers' data and delivers it all at once. For
     * HEART_RATE_CONTINUOUS a batch grows to 600 points (~1 MB), which can exceed the binder
     * limit of the app process. The SDK then drops the delivery, unsets our listener and stops
     * the tracker, without calling onError. Flushing often keeps every batch small.
     */
    private val flushIntervalMs: Long? = null,
    /**
     * When non-null, the listener is registered again if no data has arrived for this long (ms)
     * while the sensor runs and the service is connected. This recovers a tracker that the SDK
     * stopped silently. Only use it for trackers that deliver data continuously.
     */
    private val silenceTimeoutMs: Long? = null,
) : BaseSensor<C, E>(
    permissionManager, configStorage, stateStorage, configClass, entityClass,
    titleResId, descriptionResId, icon
) {
    @Volatile
    private var cachedTracker: HealthTracker? = null

    /**
     * The SDK tracker, or null while the tracking service is not connected. Only a successfully
     * obtained tracker is cached: the service connects asynchronously (and reconnects after
     * drops), so a lookup made too early must be retried rather than remembered as null.
     */
    protected val tracker: HealthTracker?
        get() {
            cachedTracker?.let { return it }
            if (!samsungHealthSensorInitializer.connectionStateFlow.value) return null
            return try {
                val ppgTypes = ppgTypes
                val created = if (ppgTypes != null) {
                    samsungHealthSensorInitializer.getTracker(trackerType, ppgTypes)
                } else {
                    samsungHealthSensorInitializer.getTracker(trackerType)
                }
                cachedTracker = created
                created
            } catch (e: Exception) {
                Log.e(name, "Failed to get HealthTracker for $name: ${e.message}")
                null
            }
        }

    private val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var connectionJob: Job? = null
    private var supervisionJob: Job? = null

    /** [SystemClock.elapsedRealtime] of the last data delivery, or of the last (re)registration. */
    @Volatile
    private var lastDataAt = 0L

    /** Maps a single raw SDK data point into this sensor's own data-point type. */
    protected abstract fun mapDataPoint(received: Long, dataPoint: DataPoint): D

    /** Wraps a batch of mapped data points into this sensor's entity. */
    protected abstract fun toEntity(dataPoints: List<D>): E

    protected val listener = samsungHealthSensorInitializer.createDataListener { dataPoints ->
        lastDataAt = SystemClock.elapsedRealtime()
        val received = System.currentTimeMillis()
        val entity = toEntity(dataPoints.map { mapDataPoint(received, it) })
        listeners.forEach { it.invoke(entity) }
    }

    override fun init() {
        super.init()

        val message = unavailableMessage ?: return
        // Since binding to the service takes a while, we subscribe to the connection stateflow
        // and check availability once it is actually bound.
        CoroutineScope(Dispatchers.IO).launch {
            samsungHealthSensorInitializer.connectionStateFlow.collect { isConnected ->
                if (!isConnected) return@collect
                if (!samsungHealthSensorInitializer.isTrackerAvailable(trackerType)) {
                    Log.w(name, "$name is unavailable")
                    stateStorage.set(SensorState(SensorState.FLAG.UNAVAILABLE, message))
                }
                this.cancel()
            }
        }
    }

    override fun onStart() {
        // onStop() unsets the listener on the cached tracker but doesn't clear it, and the
        // service's connectionStateFlow can easily stay `true` across a pause/resume (it tracks
        // the binder connection to Health service, not this specific tracker's liveness). Without
        // this, the collect below could reuse that same stale tracker on resume and go silent.
        cachedTracker = null

        // After a restart or reboot the sensor is started before the tracking service has
        // connected, so register whenever the connection comes (back) up. A StateFlow replays
        // its current value, so an already connected service registers immediately.
        connectionJob?.cancel()
        connectionJob = connectionScope.launch {
            samsungHealthSensorInitializer.connectionStateFlow.collect { isConnected ->
                if (isConnected) {
                    registerListener()
                } else {
                    // A tracker from a dropped connection is stale; fetch a new one on reconnect.
                    cachedTracker = null
                }
            }
        }

        startSupervision()
    }

    private fun registerListener() {
        lastDataAt = SystemClock.elapsedRealtime()
        try {
            tracker?.setEventListener(listener)
        } catch (_: Exception) {
            // Not supported on this device, ignore
        }
    }

    /**
     * Runs the periodic [flush] and the silence watchdog (see [flushIntervalMs] and
     * [silenceTimeoutMs]). It runs on the same main-thread scope as the connection collector, so
     * re-registration never races with it.
     *
     * The loop wakes up every [SUPERVISION_TICK_MS] and compares against
     * [SystemClock.elapsedRealtime] rather than waiting for one long delay, because coroutine
     * delays don't count time spent in deep sleep or frozen by the system. After a long pause it
     * catches up on the first tick.
     */
    private fun startSupervision() {
        supervisionJob?.cancel()
        supervisionJob = null
        if (flushIntervalMs == null && silenceTimeoutMs == null) return

        supervisionJob = connectionScope.launch {
            var lastFlushAt = SystemClock.elapsedRealtime()
            var lastTickAt = lastFlushAt
            while (isActive) {
                delay(SUPERVISION_TICK_MS)
                val now = SystemClock.elapsedRealtime()
                val sinceLastTick = now - lastTickAt
                lastTickAt = now
                if (!samsungHealthSensorInitializer.connectionStateFlow.value) continue

                // A tick that comes far too late means this process was frozen (e.g. by Samsung's
                // Freecess) or asleep, so the silence was ours, not the tracker's. Right after an
                // unfreeze the SDK is still delivering the backlog it held; registering again now
                // would stop the tracker and throw that backlog away. Ask for the data instead and
                // give the tracker a full timeout from now.
                if (sinceLastTick > SUPERVISION_TICK_MS * 3) {
                    Log.i(name, "Resumed after ${sinceLastTick / 1000}s without running; flushing $name")
                    lastDataAt = now
                    flush()
                    lastFlushAt = now
                    continue
                }

                if (silenceTimeoutMs != null && now - lastDataAt >= silenceTimeoutMs) {
                    Log.w(name, "No $name data for ${(now - lastDataAt) / 1000}s; registering the listener again")
                    reregisterListener()
                    lastFlushAt = now
                    continue
                }

                if (flushIntervalMs != null && now - lastFlushAt >= flushIntervalMs) {
                    flush()
                    lastFlushAt = now
                }
            }
        }
    }

    /** Drops the current tracker and registers [listener] on a freshly obtained one, as [onStart] does. */
    private fun reregisterListener() {
        try {
            cachedTracker?.unsetEventListener()
        } catch (_: Exception) {
            // The SDK may have already unset it; nothing to undo.
        }
        cachedTracker = null
        registerListener()
    }

    override fun onStop() {
        connectionJob?.cancel()
        connectionJob = null
        supervisionJob?.cancel()
        supervisionJob = null
        try {
            // Push out whatever is still sitting in the tracker's buffer before we tear
            // down the listener, so the last bit of data isn't lost on stop.
            flush()
            tracker?.unsetEventListener()
        } catch (_: Exception) {
            // Not supported on this device, ignore
        }
    }

    /**
     * Asks the SDK to push any data currently sitting in the tracker's internal buffer
     * right away, instead of waiting for the next scheduled delivery. Buffered data still
     * arrives through the regular [listener]/[mapDataPoint] pipeline; this only requests
     * that it be delivered now.
     *
     * Returns true if the flush request was accepted by the SDK, false if it was rejected
     * (e.g. no listener registered, or this tracker type doesn't support flushing) or if
     * the request failed outright.
     */
    open fun flush(): Boolean {
        val t = tracker ?: return false
        return try {
            t.flush()
        } catch (e: Exception) {
            Log.w(name, "Failed to flush $name: ${e.message}")
            false
        }
    }

    private companion object {
        const val SUPERVISION_TICK_MS = 10_000L
    }
}
