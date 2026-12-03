package kaist.iclab.tracker.sensor.controller

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kaist.iclab.tracker.sensor.core.Sensor
import kaist.iclab.tracker.sensor.core.SensorState
import kaist.iclab.tracker.storage.core.StateStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class BackgroundController(
    private val context: Context,
    private val controllerStateStorage: StateStorage<ControllerState>,
    override val sensors: List<Sensor<*, *>>,
    serviceNotification: ServiceNotification,
) : Controller {
    companion object {
        private val TAG = BackgroundController::class.simpleName

        /**
         * Drops only the health service type, and only when it can't be used: Android 14+ allows
         * it only with a health permission granted. Every other type is kept.
         *
         * @param healthType the health type constant, or null below Android 14 where it doesn't
         *   exist (so nothing is dropped).
         */
        internal fun dropUnusableHealthType(
            types: Collection<Int>,
            healthType: Int?,
            canUseHealthType: Boolean
        ): List<Int> = types.filter { healthType == null || it != healthType || canUseHealthType }
    }

    data class ServiceNotification(
        val channelId: String,
        val channelName: String,
        val notificationId: Int,
        val title: String,
        val description: String,
        val icon: Int
    )

    init {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val serviceChannel = NotificationChannel(
            serviceNotification.channelId,
            serviceNotification.channelName,
            NotificationManager.IMPORTANCE_DEFAULT
        )
        notificationManager.createNotificationChannel(serviceChannel)

        sensors.forEach { it.init() }
    }

    override val controllerStateFlow: StateFlow<ControllerState> = controllerStateStorage.stateFlow


    /* Use ForegroundService to collect the data 24/7*/
    private val serviceIntent = Intent(context, ControllerService::class.java)

    @RequiresPermission(Manifest.permission.POST_NOTIFICATIONS)
    override fun start() {
        context.startForegroundService(serviceIntent)
    }

    override fun stop() {
        if (ControllerService.isServiceRunning) {
            context.stopService(serviceIntent)
        } else {
            sensors.forEach { it.stop() }
            if (controllerStateStorage.get().flag != ControllerState.FLAG.READY) {
                controllerStateStorage.set(ControllerState(ControllerState.FLAG.READY))
            }
        }
    }

    class ControllerService : Service() {
        companion object {
            private val TAG = ControllerService::class.simpleName
            var isServiceRunning = false

            /** How long the watch must read as off-wrist before sensors are paused. */
            private const val OFF_WRIST_PAUSE_DELAY_MS = 10_000L

            /**
             * How often to drain the sensors' own buffers. Short enough that a stall costs a
             * minute of delivery rather than a whole session, long enough not to be a wake-up
             * source in its own right.
             */
            private const val SENSOR_FLUSH_INTERVAL_MS = 60_000L

            /** Android 14+ allows the health service type only with one of these granted. */
            private val HEALTH_SERVICE_TYPE_PERMISSIONS = listOfNotNull(
                Manifest.permission.ACTIVITY_RECOGNITION,
                Manifest.permission.BODY_SENSORS,
                if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.HIGH_SAMPLING_RATE_SENSORS else null
            )
        }

        private lateinit var stateStorage: StateStorage<ControllerState>
        private lateinit var sensors: List<Sensor<*, *>>
        private lateinit var serviceNotification: ServiceNotification
        private var partialSensingAllowed: Boolean = false
        private var restartAfterProcessDeath: Boolean = true
        private var onCollectionStartFailed: () -> Unit = {}
        private var decorateServiceNotification: (Context, NotificationCompat.Builder, Int) -> Unit =
            { _, _, _ -> }

        private lateinit var offBodyDetector: OffBodyDetector
        private var offBodyDetectionEnabled: () -> Boolean = { true }
        private var serviceScope: CoroutineScope? = null
        private var offBodyJob: Job? = null
        private var flushJob: Job? = null

        override fun onCreate() {
            super.onCreate()
            resolveDependencies()
        }

        override fun onBind(intent: Intent?): Binder? = null
        override fun onDestroy() {
            stop()
        }

        private fun resolveDependencies() {
            val provider = application as? BackgroundControllerDependenciesProvider
                ?: throw IllegalStateException(
                    "${application::class.java.name} must implement " +
                        "BackgroundControllerDependenciesProvider to use BackgroundController"
                )
            val dependencies = provider.provideBackgroundControllerDependencies()

            stateStorage = dependencies.controllerStateStorage
            sensors = dependencies.sensors
            serviceNotification = dependencies.serviceNotification
            partialSensingAllowed = dependencies.allowPartialSensing
            restartAfterProcessDeath = dependencies.restartAfterProcessDeath
            onCollectionStartFailed = dependencies.onCollectionStartFailed
            decorateServiceNotification = dependencies.decorateServiceNotification
            offBodyDetector = dependencies.offBodyDetector
            offBodyDetectionEnabled = dependencies.offBodyDetectionEnabled
        }

        private fun run() {
            // A second start command (e.g. Start tapped twice) reaches onStartCommand again. Running
            // the rest again would replace offBodyJob without cancelling it, leaving an extra
            // wrist-state collector running. serviceScope is set on every start, even when
            // off-body detection is off and there is no offBodyJob.
            if (serviceScope != null) {
                Log.i(TAG, "Already running; ignoring the repeated start")
                return
            }

            // Now do the rest of the work after startForeground is called
            if (!(partialSensingAllowed) && sensors.any { it.sensorStateFlow.value.flag == SensorState.FLAG.DISABLED }) {
                stateStorage.set(
                    ControllerState(
                        ControllerState.FLAG.DISABLED,
                        "Some sensors are disabled"
                    )
                )
                throw Exception("Some sensors are disabled")
            }

            stateStorage.set(ControllerState(ControllerState.FLAG.RUNNING))
            // One sensor failing to start must not take the others down with it (the caller's
            // catch stops everything). A failed sensor stays ENABLED, so it shows as not running.
            sensors.filter { it.sensorStateFlow.value.flag == SensorState.FLAG.ENABLED }
                .forEach { sensor ->
                    try {
                        sensor.start()
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to start sensor ${sensor.id}", e)
                    }
                }
            isServiceRunning = true

            serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

            // Samsung's health service buffers sensor data in its own process, which keeps
            // running while this one is starved of CPU. Draining on a timer means that whenever
            // this process is scheduled again it collects whatever piled up, instead of leaving
            // it to the SDK's own delivery. The timer cannot tick while this process is held, and
            // that is the point: it fires on the way out, so a stall delays data instead of
            // losing it. Started before the off-body branch below returns, so it runs either way.
            flushJob = serviceScope?.launch {
                while (isActive) {
                    delay(SENSOR_FLUSH_INTERVAL_MS)
                    sensors.forEach { sensor ->
                        try {
                            sensor.flush()
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to flush ${sensor.id}", e)
                        }
                    }
                }
            }

            if (!offBodyDetectionEnabled()) {
                Log.i(TAG, "Off-body detection is turned off; sensors run whether or not the watch is worn")
                return
            }

            // Start off-body detection and observe wrist state
            offBodyDetector.start()
            offBodyJob = serviceScope?.launch {
                offBodyDetector.isOnWrist.collectLatest { isWorn ->
                    if (!isWorn) {
                        // Pause only once the watch has stayed off the wrist for a while. A loose
                        // strap or a quick adjustment flips the reading for a moment; collectLatest
                        // cancels this wait as soon as the watch reads as worn again.
                        delay(OFF_WRIST_PAUSE_DELAY_MS.milliseconds)
                        if (stateStorage.get().flag == ControllerState.FLAG.RUNNING) {
                            pauseSensors()
                        }
                    } else if (stateStorage.get().flag == ControllerState.FLAG.PAUSED) {
                        resumeSensors()
                    }
                }
            }
        }

        /**
         * Pause all running sensors because the watch is not being worn.
         * The foreground service stays alive to keep the off-body listener active.
         */
        // Pause and resume run on the main thread outside any try, at every watch handover, so a
        // sensor that throws must not crash the app or leave the other sensors in the old state.
        private fun pauseSensors() {
            Log.i(TAG, "Pausing sensors — watch not worn")
            sensors.filter { it.sensorStateFlow.value.flag == SensorState.FLAG.RUNNING }
                .forEach { sensor ->
                    try {
                        sensor.stop()
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to pause sensor ${sensor.id}", e)
                    }
                }
            stateStorage.set(ControllerState(ControllerState.FLAG.PAUSED, "Watch not worn"))
        }

        /**
         * Resume sensors that were paused because the watch was not worn.
         */
        private fun resumeSensors() {
            Log.i(TAG, "Resuming sensors — watch is worn again")
            stateStorage.set(ControllerState(ControllerState.FLAG.RUNNING))
            sensors.filter { it.sensorStateFlow.value.flag == SensorState.FLAG.ENABLED }
                .forEach { sensor ->
                    try {
                        sensor.start()
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to resume sensor ${sensor.id}", e)
                    }
                }
        }

        private fun stop() {
            // Clean up off-body detection
            offBodyJob?.cancel()
            offBodyJob = null
            flushJob?.cancel()
            flushJob = null
            serviceScope?.cancel()
            serviceScope = null
            if (::offBodyDetector.isInitialized) {
                offBodyDetector.stop()
            }

            isServiceRunning = false
            stateStorage.set(ControllerState(ControllerState.FLAG.READY))
            sensors.filter {
                it.sensorStateFlow.value.flag == SensorState.FLAG.RUNNING
            }.forEach { sensor ->
                try {
                    sensor.stop()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to stop sensor ${sensor.id}", e)
                }
            }
            stopSelf()
            stopForeground(STOP_FOREGROUND_REMOVE)
        }

        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            // CRITICAL: Call startForeground IMMEDIATELY - this must happen within 5 seconds
            try {
                if (!::stateStorage.isInitialized || !::serviceNotification.isInitialized) {
                    resolveDependencies()
                }
                val notificationProps = getNotificationProperties()
                ensureNotificationChannel(notificationProps.channelId)
                val notification = buildNotification(notificationProps)
                val serviceType = getServiceType()

                this.startForeground(notificationProps.notificationId, notification, serviceType)
                run()
            } catch (e: Exception) {
                Log.e(TAG, "Error in onStartCommand", e)
                postEmergencyNotification()
                stop()
                // stop() removes the emergency notification, so this is what the participant sees.
                try {
                    onCollectionStartFailed()
                } catch (callbackError: Exception) {
                    Log.e(TAG, "Could not report the failed start", callbackError)
                }
            }
            return if (restartAfterProcessDeath) START_STICKY else START_NOT_STICKY
        }

        private data class NotificationProperties(
            val channelId: String,
            val notificationId: Int,
            val icon: Int,
            val title: String,
            val description: String
        )

        private fun getNotificationProperties(): NotificationProperties {
            val channelId = try {
                serviceNotification.channelId
            } catch (_: Exception) {
                "default_channel"
            }

            val notificationId = try {
                serviceNotification.notificationId
            } catch (_: Exception) {
                1
            }

            val icon = try {
                serviceNotification.icon
            } catch (_: Exception) {
                android.R.drawable.ic_dialog_info
            }

            val title = try {
                serviceNotification.title
            } catch (_: Exception) {
                "Service"
            }

            val description = try {
                serviceNotification.description
            } catch (_: Exception) {
                "Running"
            }

            return NotificationProperties(channelId, notificationId, icon, title, description)
        }

        private fun ensureNotificationChannel(channelId: String) {
            try {
                val notificationManager =
                    getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                if (notificationManager.getNotificationChannel(channelId) == null) {
                    val channelName = try {
                        serviceNotification.channelName
                    } catch (_: Exception) {
                        "Default Channel"
                    }
                    val channel = NotificationChannel(
                        channelId,
                        channelName,
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                    notificationManager.createNotificationChannel(channel)
                }
            } catch (_: Exception) {
                // Channel creation failed, will use default
            }
        }

        private fun buildNotification(props: NotificationProperties): android.app.Notification {
            // Create intent to open the app's main launcher activity
            val packageName = this.applicationContext.packageName
            val launchIntent =
                this.applicationContext.packageManager.getLaunchIntentForPackage(packageName)
            val pendingIntent = if (launchIntent != null) {
                launchIntent.flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                PendingIntent.getActivity(
                    this.applicationContext,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            } else {
                null
            }

            val builder = NotificationCompat.Builder(
                this.applicationContext,
                props.channelId
            )
                .setSmallIcon(props.icon)
                .setContentTitle(props.title)
                .setContentText(props.description)
                .setOngoing(true)

            if (pendingIntent != null) {
                builder.setContentIntent(pendingIntent)
            }

            // The service must still start if the app's extra decoration fails.
            try {
                decorateServiceNotification(applicationContext, builder, props.notificationId)
            } catch (e: Exception) {
                Log.e(TAG, "Could not decorate the collection notification", e)
            }

            return builder.build()
        }

        private fun getServiceType(): Int {
            val defaultServiceType =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }

            return try {
                requiredForegroundServiceType()
            } catch (_: Exception) {
                defaultServiceType
            }
        }

        private fun postEmergencyNotification() {
            try {
                val notificationManager =
                    getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                if (notificationManager.getNotificationChannel("default_channel") == null) {
                    val channel = NotificationChannel(
                        "default_channel",
                        "Default Channel",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                    notificationManager.createNotificationChannel(channel)
                }

                // Create intent to open the app's main launcher activity
                val packageName = this.applicationContext.packageName
                val launchIntent =
                    this.applicationContext.packageManager.getLaunchIntentForPackage(packageName)
                val pendingIntent = if (launchIntent != null) {
                    launchIntent.flags =
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    PendingIntent.getActivity(
                        this.applicationContext,
                        0,
                        launchIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                } else {
                    null
                }

                val builder = NotificationCompat.Builder(
                    this.applicationContext,
                    "default_channel"
                )
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Service")
                    .setContentText("Error occurred")
                    .setOngoing(true)

                if (pendingIntent != null) {
                    builder.setContentIntent(pendingIntent)
                }

                val notification = builder.build()

                val serviceType =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    } else {
                        0
                    }
                this.startForeground(1, notification, serviceType)
            } catch (_: Exception) {
                // Failed to post emergency notification
            }
        }

        private fun requiredForegroundServiceType(): Int {
            // Allowed service types as declared in AndroidManifest.xml:
            // health|specialUse|location|connectedDevice
            val allowedServiceTypes = setOfNotNull(
                if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else null,
                if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else null,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )

            val defaultServiceType =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

            // Get all service types from enabled sensors, but filter to only allowed types
            val calculatedTypes = sensors.asSequence().filter {
                it.sensorStateFlow.value.flag in listOf(
                    SensorState.FLAG.ENABLED,
                    SensorState.FLAG.RUNNING
                )
            }.flatMap { it.foregroundServiceTypes.toList() }
                .toSet()
                .filter { it in allowedServiceTypes } // Only keep types declared in manifest
                .let { types ->
                    val healthType =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else null
                    dropUnusableHealthType(types, healthType, canUseHealthServiceType())
                }

            // Combine allowed types with default
            return calculatedTypes.fold(defaultServiceType) { acc, type -> acc or type }
        }

        /**
         * Sleep and Exercise read Samsung Health data, so they can be enabled with none of these
         * permissions granted. Requesting the health type then would make startForeground throw
         * and stop every sensor, while those sensors work under the default type anyway.
         */
        private fun canUseHealthServiceType(): Boolean =
            HEALTH_SERVICE_TYPE_PERMISSIONS.any {
                ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
            }
    }
}
