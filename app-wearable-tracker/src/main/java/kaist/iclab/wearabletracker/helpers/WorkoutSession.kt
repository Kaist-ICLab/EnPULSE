package kaist.iclab.wearabletracker.helpers

import android.content.Context
import android.util.Log
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.clearUpdateCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseEndReason
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.endExercise
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.getCurrentExerciseInfo
import androidx.health.services.client.startExercise
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs a Health Services exercise for as long as collection runs (pradipta/testing only), so
 * Wear OS treats EnPULSE the way it treats a workout app and keeps it running with the screen
 * off. The collection service's `health` foreground type and its workout ongoing activity
 * (CollectionOngoingActivity) are the other two parts of that; this is the session itself.
 *
 * The exercise asks for no data types and no GPS: it is only there to keep the app running. All
 * sensor data still comes from EnPULSE's own sensors, and the watch has no reason to raise its
 * heart rate sampling for it.
 *
 * Only one app can run an exercise at a time. EnPULSE never takes over a workout another app is
 * running; while one is, it checks again every few minutes and starts its own once that ends.
 */
class WorkoutSession(context: Context, private val scope: CoroutineScope) {
    companion object {
        private const val TAG = "WorkoutSession"
        private const val RETRY_DELAY_MS = 5 * 60_000L
    }

    private val client = HealthServices.getClient(context).exerciseClient
    private val mutex = Mutex()

    // Both only touched while holding mutex.
    private var wanted = false
    private var retryJob: Job? = null

    private val config = ExerciseConfig.builder(ExerciseType.WORKOUT)
        .setDataTypes(emptySet())
        .setIsAutoPauseAndResumeEnabled(false)
        .setIsGpsEnabled(false)
        .build()

    private val callback = object : ExerciseUpdateCallback {
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            val info = update.exerciseStateInfo
            if (!info.state.isEnded) return
            serially {
                if (!wanted) return@serially
                // Ended while collection still runs: another app started a workout, or the
                // system ended it. Try again later rather than taking the watch back from that app.
                Log.w(TAG, "Workout ended while collecting: ${endReasonName(info.endReason)}")
                scheduleRetry()
            }
        }

        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
        override fun onRegistered() = Unit
        override fun onRegistrationFailed(throwable: Throwable) {
            Log.e(TAG, "Could not register for workout updates", throwable)
        }

        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) = Unit
    }

    /** Collection is running: start a workout, unless one of ours already is. */
    fun start() = serially {
        wanted = true
        ensureStarted()
    }

    /** Collection stopped (or the session is turned off): end our workout if there is one. */
    fun stop() = serially {
        wanted = false
        retryJob?.cancel()
        retryJob = null
        endIfOwned()
    }

    /** Runs [block] on [scope], one at a time, in the order the calls were made. */
    private fun serially(block: suspend () -> Unit) {
        scope.launch { mutex.withLock { block() } }
    }

    private suspend fun ensureStarted() {
        try {
            when (client.getCurrentExerciseInfo().exerciseTrackedStatus) {
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS -> {
                    // Started by an earlier process; Health Services kept it. Listen again.
                    client.setUpdateCallback(callback)
                    Log.i(TAG, "Workout already running")
                    return
                }

                ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS -> {
                    Log.i(TAG, "Another app is running a workout; checking again later")
                    scheduleRetry()
                    return
                }
            }
            if (ExerciseType.WORKOUT !in client.getCapabilities().supportedExerciseTypes) {
                // Not worth retrying: this watch will never support it.
                Log.w(TAG, "This watch does not support a generic workout; running without one")
                return
            }
            client.setUpdateCallback(callback)
            client.startExercise(config)
            Log.i(TAG, "Workout started")
        } catch (e: Exception) {
            Log.e(TAG, "Could not start the workout; retrying later", e)
            scheduleRetry()
        }
    }

    private suspend fun endIfOwned() {
        try {
            val status = client.getCurrentExerciseInfo().exerciseTrackedStatus
            if (status != ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) return
            client.endExercise()
            client.clearUpdateCallback(callback)
            Log.i(TAG, "Workout ended")
        } catch (e: Exception) {
            Log.e(TAG, "Could not end the workout", e)
        }
    }

    /** Call while holding mutex. */
    private fun scheduleRetry() {
        if (retryJob != null) return
        retryJob = scope.launch {
            delay(RETRY_DELAY_MS)
            mutex.withLock {
                retryJob = null
                if (wanted) ensureStarted()
            }
        }
    }

    private fun endReasonName(reason: Int): String = when (reason) {
        ExerciseEndReason.AUTO_END_SUPERSEDED -> "another app started a workout"
        ExerciseEndReason.AUTO_END_PERMISSION_LOST -> "permission lost"
        ExerciseEndReason.AUTO_END_PAUSE_EXPIRED -> "paused too long"
        ExerciseEndReason.AUTO_END_MISSING_LISTENER -> "no listener"
        ExerciseEndReason.USER_END -> "ended by the user"
        else -> "reason $reason"
    }
}
