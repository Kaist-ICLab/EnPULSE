package kaist.iclab.mobiletracker.ui.screens.settings.sensor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.ScreenDescription
import kaist.iclab.mobiletracker.ui.components.SectionTitle
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.utils.AppToast
import kaist.iclab.mobiletracker.viewmodels.settings.SettingsViewModel
import kaist.iclab.tracker.sensor.controller.ControllerState
import org.koin.androidx.compose.koinViewModel

/**
 * Sensor data collection screen (Figma "센서 데이터 수집"): toggles for the campaign's phone
 * sensors, then the campaign's watch sensors (read-only, see [WatchSensorRow]).
 */
@Composable
fun PhoneSensorConfigSettingsScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val controllerState = viewModel.controllerState.collectAsState().value
    val isCollecting = controllerState.flag == ControllerState.FLAG.RUNNING
    val filteredSensorMap by viewModel.sensorState.collectAsState()
    val sensorList = filteredSensorMap.toList()
    val watchSensorIds by viewModel.activeWatchSensorIds.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(
            title = stringResource(R.string.menu_phone_sensor),
            onBack = { navController.popBackStack() }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DesignTokens.ScreenPadding)
                .padding(bottom = DesignTokens.ScreenPadding)
        ) {
            ScreenDescription(text = stringResource(R.string.phone_sensor_screen_description))
            Spacer(Modifier.height(4.dp))

            SectionTitle(text = stringResource(R.string.settings_sensor_section_phone))
            MenuCard {
                if (sensorList.isEmpty()) {
                    Text(
                        text = stringResource(R.string.phone_sensor_empty_config),
                        textAlign = TextAlign.Center,
                        color = AppColors.TextSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 32.dp)
                    )
                } else {
                    sensorList.forEachIndexed { index, (sensorName, sensorStateFlow) ->
                        SensorCard(
                            sensorName = sensorName,
                            sensorStateFlow = sensorStateFlow,
                            isControllerRunning = isCollecting,
                            showDivider = index < sensorList.lastIndex,
                            onToggle = {
                                if (isCollecting) {
                                    AppToast.show(context, R.string.turn_off_data_collection_first)
                                } else {
                                    viewModel.toggleSensor(sensorName)
                                }
                            }
                        )
                    }
                }
            }

            if (watchSensorIds.isNotEmpty()) {
                Spacer(Modifier.height(DesignTokens.CardSpacing))
                SectionTitle(text = stringResource(R.string.settings_sensor_section_watch))
                MenuCard {
                    watchSensorIds.forEachIndexed { index, sensorId ->
                        WatchSensorRow(
                            sensorId = sensorId,
                            showDivider = index < watchSensorIds.lastIndex
                        )
                    }
                }
            }
        }
    }
}
