package kaist.iclab.mobiletracker.navigation

/**
 * Sealed class representing all screens in the app.
 * Used for type-safe navigation.
 */
sealed class Screen(val route: String) {
    object Login : Screen("login")
    object Onboarding : Screen("onboarding")
    object ChangePassword : Screen("change_password")

    // Main tabs
    object Home : Screen("home")
    object Data : Screen("data")
    object Sync : Screen("sync")
    object Devices : Screen("devices")
    object Setting : Screen("setting")

    // Settings sub-screens
    object Account : Screen("account")
    object Campaign : Screen("campaign")
    object Language : Screen("language")
    object Permission : Screen("permission")
    object PhoneSensor : Screen("phone_sensor")

    object ServerSync : Screen("server_sync")
    object ServerConnection : Screen("server_connection")
    object About : Screen("about")

    // Data screen sub-screens
    object SensorDetail : Screen("sensor_detail/{sensorId}") {
        fun createRoute(sensorId: String) = "sensor_detail/$sensorId"
    }
}

