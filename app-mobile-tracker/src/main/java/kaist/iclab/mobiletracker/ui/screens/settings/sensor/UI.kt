package kaist.iclab.mobiletracker.ui.screens.settings.sensor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kaist.iclab.mobiletracker.ui.components.IconMenuRow
import kaist.iclab.mobiletracker.ui.components.toggle.Toggle
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.ui.utils.getSensorDescriptionResId
import kaist.iclab.mobiletracker.ui.utils.getSensorDisplayName
import kaist.iclab.tracker.sensor.core.SensorState
import kotlinx.coroutines.flow.StateFlow
import kaist.iclab.mobiletracker.ui.utils.getSensorIcon as getSensorIconById

/**
 * Phone sensor row (Figma "setting/Icon Menu" with a toggle): tinted icon, name, description
 * and a 0.7-scale [Toggle]. The whole row toggles the sensor.
 */
@Composable
fun SensorCard(
    modifier: Modifier = Modifier,
    sensorName: String,
    sensorStateFlow: StateFlow<SensorState>,
    isControllerRunning: Boolean,
    onToggle: () -> Unit,
    showDivider: Boolean = false
) {
    val sensorState = sensorStateFlow.collectAsState().value
    val isSensorEnabled = sensorState.flag == SensorState.FLAG.RUNNING ||
            sensorState.flag == SensorState.FLAG.ENABLED

    IconMenuRow(
        title = getLocalizedSensorTitle(sensorName),
        icon = getSensorIcon(sensorName),
        iconTint = AppColors.getSensorColor(sensorName),
        modifier = modifier,
        description = getSensorDescription(sensorName),
        showDivider = showDivider,
        onClick = onToggle,
        trailing = {
            Toggle(
                checked = isSensorEnabled,
                onCheckedChange = { onToggle() },
                enabled = !isControllerRunning
            )
        }
    )
}

/**
 * Watch sensor row: same layout as [SensorCard], but read-only. The phone only knows which
 * watch sensors the campaign collects and has no way to switch them, so the toggle is shown
 * on and disabled.
 */
@Composable
fun WatchSensorRow(
    sensorId: String,
    modifier: Modifier = Modifier,
    showDivider: Boolean = false
) {
    IconMenuRow(
        title = getSensorDisplayName(sensorId),
        icon = getSensorIconById(sensorId),
        iconTint = AppColors.getSensorColor(sensorId),
        modifier = modifier,
        description = stringResource(getSensorDescriptionResId(sensorId)),
        showDivider = showDivider,
        trailing = {
            Toggle(checked = true, onCheckedChange = {}, enabled = false)
        }
    )
}
