package kaist.iclab.mobiletracker.ui.screens.home

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.net.toUri
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.DisabledSensorsWarningDialog
import kaist.iclab.mobiletracker.ui.components.FullScreenIntentPermissionDialog
import kaist.iclab.mobiletracker.ui.components.SectionTitle
import kaist.iclab.mobiletracker.ui.screens.settings.sensor.getLocalizedSensorTitle
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.utils.AppToast
import kaist.iclab.mobiletracker.utils.NotificationHelper
import kaist.iclab.mobiletracker.viewmodels.home.HomeViewModel
import kaist.iclab.mobiletracker.viewmodels.settings.SettingsUiEvent
import kaist.iclab.mobiletracker.viewmodels.settings.SettingsViewModel
import kaist.iclab.mobiletracker.webapp.WebAppActivity
import kaist.iclab.mobiletracker.webapp.WebAppConfig
import kaist.iclab.mobiletracker.webapp.WebAppRegistry
import kaist.iclab.tracker.sensor.core.SensorState
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Home tab (Figma "홈 (Home)"): greeting header, the tracking status card with the start/stop
 * data collection button, the Galaxy Watch connection, and the campaign's web apps.
 *
 * Starting collection goes through the same checks the Settings screen used: full-screen intent
 * permission, then a warning for disabled campaign sensors, then the notification permission.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = koinViewModel(),
    settingsViewModel: SettingsViewModel = koinViewModel(),
    webAppRegistry: WebAppRegistry = koinInject()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val sensorStateMap by settingsViewModel.sensorState.collectAsState()
    val webApps by webAppRegistry.webAppsFlow.collectAsState()

    // Collect one-shot UI events (toasts) from the start/stop flow
    LaunchedEffect(Unit) {
        settingsViewModel.uiEvent.collect { event ->
            when (event) {
                is SettingsUiEvent.ShowToast -> AppToast.show(context, event.messageResId)
            }
        }
    }

    var showFullScreenIntentWarning by remember { mutableStateOf(false) }
    var showDisabledSensorsWarning by remember { mutableStateOf(false) }
    var pendingDisabledSensorKeys by remember { mutableStateOf<List<String>>(emptyList()) }

    fun onToggleCollection() {
        if (uiState.isTrackingActive) {
            settingsViewModel.stopLogging()
            return
        }
        if (!NotificationHelper.canUseFullScreenIntent(context)) {
            showFullScreenIntentWarning = true
            return
        }
        val notEnabled = sensorStateMap.filter { (_, stateFlow) ->
            val flag = stateFlow.value.flag
            flag == SensorState.FLAG.DISABLED || flag == SensorState.FLAG.UNAVAILABLE
        }.keys.toList()
        if (notEnabled.isNotEmpty()) {
            pendingDisabledSensorKeys = notEnabled
            showDisabledSensorsWarning = true
        } else {
            proceedToNotificationCheck(context, settingsViewModel)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppHeader(title = stringResource(R.string.home_hello, uiState.userName ?: ""))

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = Styles.SCREEN_HORIZONTAL_PADDING,
                        end = Styles.SCREEN_HORIZONTAL_PADDING,
                        bottom = Styles.BOTTOM_PADDING
                    ),
                verticalArrangement = Arrangement.spacedBy(Styles.SECTION_SPACING)
            ) {
                TrackingStatusCard(
                    campaignName = uiState.campaignName,
                    campaignDescription = uiState.campaignDescription,
                    startDate = uiState.campaignStartDate,
                    endDate = uiState.campaignEndDate,
                    progress = uiState.campaignProgress,
                    isCollecting = uiState.isTrackingActive,
                    onToggleCollection = { onToggleCollection() }
                )

                SectionTitle(text = stringResource(R.string.home_section_devices))
                NearbyDevicesCard(
                    watchStatus = uiState.watchStatus,
                    connectedDevices = uiState.connectedDevices
                )

                SectionTitle(text = stringResource(R.string.home_section_web_apps))
                WebAppsCard(
                    webApps = webApps,
                    onOpenWebApp = { webApp -> launchWebApp(context, webApp) }
                )
            }
        }

        FullScreenIntentPermissionDialog(
            showDialog = showFullScreenIntentWarning,
            onDismiss = { showFullScreenIntentWarning = false },
            onConfirm = {
                showFullScreenIntentWarning = false
                NotificationHelper.openFullScreenIntentSettings(context)
            }
        )

        DisabledSensorsWarningDialog(
            showDialog = showDisabledSensorsWarning,
            sensorNames = pendingDisabledSensorKeys.map { getLocalizedSensorTitle(it) },
            onDismiss = { showDisabledSensorsWarning = false },
            onConfirm = {
                showDisabledSensorsWarning = false
                proceedToNotificationCheck(context, settingsViewModel)
            }
        )
    }
}

/** Opens [webApp] in [WebAppActivity]. */
private fun launchWebApp(context: Context, webApp: WebAppConfig) {
    val intent = Intent(context, WebAppActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
        data = "webapp://${webApp.id}".toUri()
        putExtra(WebAppActivity.EXTRA_URL, webApp.url)
        putExtra(WebAppActivity.EXTRA_WEBAPP_ID, webApp.id)
    }
    context.startActivity(intent)
}

/**
 * Checks whether the POST_NOTIFICATIONS permission is granted.
 */
private fun hasNotificationPermission(context: Context): Boolean {
    return ActivityCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

/**
 * Requests the notification permission if needed, then starts logging. This is the final step
 * of the start flow, reached either directly (no disabled sensors) or after the user confirms
 * "Start Anyway" on the disabled-sensors warning dialog.
 */
private fun proceedToNotificationCheck(context: Context, settingsViewModel: SettingsViewModel) {
    if (hasNotificationPermission(context)) {
        settingsViewModel.startLogging()
    } else {
        settingsViewModel.requestNotificationPermission()
    }
}
