package kaist.iclab.wearabletracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.wear.ambient.AmbientLifecycleObserver
import kaist.iclab.tracker.permission.AndroidPermissionManager
import kaist.iclab.wearabletracker.helpers.PermissionHelper
import kaist.iclab.wearabletracker.theme.WearableTrackerTheme
import kaist.iclab.wearabletracker.ui.SettingsScreen
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    val permissionManager by inject<AndroidPermissionManager>()

    /**
     * Makes this an ambient-aware activity, so when the screen times out the watch keeps the app
     * on screen in ambient mode instead of going back to the watch face. While the app stays in
     * the foreground, Samsung's Freecess doesn't freeze it, and the sensor data keeps coming.
     * This depends on the watch's always-on display setting being on.
     */
    private val ambientObserver = AmbientLifecycleObserver(
        this,
        object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {}
            override fun onUpdateAmbient() {}
            override fun onExitAmbient() {}
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        lifecycle.addObserver(ambientObserver)

        permissionManager.bind(this)

        // Check notification permission at app start
        PermissionHelper.checkNotificationPermission(permissionManager)
        setContent {
            WearableTrackerTheme {
                SettingsScreen(androidPermissionManager = permissionManager)
            }
        }
    }
}
