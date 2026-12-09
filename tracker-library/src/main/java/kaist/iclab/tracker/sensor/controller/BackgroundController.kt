package kaist.iclab.tracker.sensor.controller

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.annotation.RequiresPermission
import kaist.iclab.tracker.sensor.core.Sensor
import kaist.iclab.tracker.storage.core.StateStorage
import kotlinx.coroutines.flow.StateFlow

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

}
