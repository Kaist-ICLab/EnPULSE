package kaist.iclab.mobiletracker.ui.screens.onboarding

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.samsung.android.sdk.health.data.request.DataTypes
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.IconMenuRow
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.RowDivider
import kaist.iclab.mobiletracker.ui.components.SectionTitle
import kaist.iclab.mobiletracker.ui.screens.settings.permission.getPermissionDescription
import kaist.iclab.mobiletracker.ui.screens.settings.permission.getPermissionIcon
import kaist.iclab.mobiletracker.ui.screens.settings.permission.getPermissionName
import kaist.iclab.mobiletracker.ui.screens.settings.permission.getPermissionStatusText
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.ui.utils.getSensorDisplayName
import kaist.iclab.mobiletracker.ui.utils.getSensorIcon
import kaist.iclab.mobiletracker.viewmodels.onboarding.OnboardingPermission
import kaist.iclab.mobiletracker.viewmodels.onboarding.OnboardingViewModel
import kaist.iclab.tracker.permission.Permission
import kaist.iclab.tracker.permission.PermissionState
import kaist.iclab.tracker.permission.getPermissionState

/**
 * Figma "Onboarding - permission" (19:1242 without sensors, 20:25 with them): one permission,
 * why it is needed, the campaign sensors that use it, and Allow / Later.
 *
 * @param onAllow asks for the permission; the flow moves on when the user returns.
 * @param onGranted called once the permission shows as granted (in case no return is noticed).
 * @param onSkip moves on without asking.
 */
@Composable
internal fun PermissionStep(
    step: OnboardingPermission,
    permissionStates: Map<String, PermissionState>,
    onAllow: (Permission) -> Unit,
    onGranted: () -> Unit,
    onSkip: () -> Unit
) {
    val permission = step.permission
    val state = permission.getPermissionState(permissionStates)

    LaunchedEffect(state) {
        if (state == PermissionState.GRANTED) onGranted()
    }

    OnboardingPage {
        OnboardingTitle(stringResource(R.string.onboarding_permission_title))
        Spacer(Modifier.height(Styles.SPACING_TITLE_BODY))
        // Illustration slot: the design has no artwork yet.
        Box(
            modifier = Modifier
                .size(Styles.ILLUSTRATION_WIDTH, Styles.ILLUSTRATION_HEIGHT)
                .clip(Styles.ILLUSTRATION_SHAPE)
                .background(AppColors.BorderLight)
        )
        Spacer(Modifier.height(Styles.SPACING_ILLUSTRATION_BELOW))
        OnboardingTitle(permissionTitle(permission))
        OnboardingBody(permissionReason(permission))
        Spacer(Modifier.height(Styles.SPACING_SECTION))

        if (step.sensorIds.isNotEmpty()) {
            SectionTitle(
                text = stringResource(R.string.onboarding_permission_sensors_title),
                modifier = Modifier.fillMaxWidth()
            )
            MenuCard {
                step.sensorIds.forEachIndexed { index, sensorId ->
                    SensorRow(sensorId)
                    if (index < step.sensorIds.lastIndex) RowDivider()
                }
            }
            Spacer(Modifier.height(Styles.SPACING_BEFORE_BUTTONS))
        }

        OnboardingButtonPair(
            primaryText = stringResource(R.string.onboarding_permission_allow),
            onPrimary = {
                if (state == PermissionState.GRANTED) onSkip() else onAllow(permission)
            },
            secondaryText = stringResource(R.string.onboarding_permission_later),
            onSecondary = onSkip
        )
    }
}

/** Figma "onboarding/Sensor": tinted icon and sensor name, no chevron. */
@Composable
private fun SensorRow(sensorId: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = Styles.ROW_HORIZONTAL_PADDING,
                vertical = Styles.SENSOR_ROW_VERTICAL_PADDING
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = getSensorIcon(sensorId),
            contentDescription = null,
            tint = AppColors.PrimaryColor,
            modifier = Modifier.size(DesignTokens.IconSize)
        )
        Spacer(Modifier.width(Styles.ROW_ICON_SPACING))
        Text(
            text = getSensorDisplayName(sensorId),
            fontSize = Styles.ROW_FONT_SIZE,
            lineHeight = Styles.ROW_LINE_HEIGHT,
            color = AppColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Figma "Onboarding - check" (19:2564): the asked-for permissions still not granted. Each row asks
 * again (or opens the settings page when Android no longer shows the dialog).
 */
@Composable
internal fun DeniedPermissionsStep(
    denied: List<Permission>,
    permissionStates: Map<String, PermissionState>,
    onRequest: (Permission) -> Unit,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current
    OnboardingPage {
        OnboardingTitle(stringResource(R.string.onboarding_denied_title))
        Spacer(Modifier.height(Styles.SPACING_TITLE_BODY))
        OnboardingBody(stringResource(R.string.onboarding_denied_description))
        Spacer(Modifier.height(Styles.SPACING_SECTION))

        if (denied.isNotEmpty()) {
            MenuCard {
                denied.forEachIndexed { index, permission ->
                    val state = permission.getPermissionState(permissionStates)
                    IconMenuRow(
                        title = permissionTitle(permission),
                        icon = permissionIcon(permission),
                        iconTint = AppColors.PrimaryColor,
                        status = getPermissionStatusText(context, state),
                        statusColor = deniedStatusColor(state),
                        description = permissionShortDescription(permission),
                        showDivider = index < denied.lastIndex,
                        onClick = {
                            if (state != PermissionState.UNSUPPORTED) onRequest(permission)
                        }
                    )
                }
            }
            Spacer(Modifier.height(Styles.SPACING_SECTION))
        }

        OnboardingBody(stringResource(R.string.onboarding_denied_note))
        Spacer(Modifier.height(Styles.SPACING_NOTE_BUTTON))
        OnboardingConfirmButton(text = stringResource(R.string.ok), onClick = onConfirm)
    }
}

/** Not yet asked: plain text; refused or blocked: red (Figma 요청 안됨 / 거부됨). */
private fun deniedStatusColor(state: PermissionState) = when (state) {
    PermissionState.NOT_REQUESTED -> AppColors.TextPrimary
    PermissionState.GRANTED -> AppColors.PrimaryColor
    else -> AppColors.ErrorColor
}

/**
 * Whether asking for this permission should first explain the settings page it opens. A missing
 * Samsung Health goes to the store instead, so it has nothing to explain.
 */
internal fun Permission.needsInstructions(states: Map<String, PermissionState>): Boolean {
    val state = getPermissionState(states)
    return instructionResId != null &&
        state != PermissionState.GRANTED &&
        state != PermissionState.APP_NOT_INSTALLED
}

private fun Permission.isNearbyDevices() = this == OnboardingViewModel.NearbyDevicesPermission

@Composable
private fun permissionTitle(permission: Permission): String {
    if (permission.isNearbyDevices()) return stringResource(R.string.onboarding_permission_nearby_devices)
    // Permissions without a localized name (e.g. accessibility) fall back to their English name.
    return getPermissionName(LocalContext.current, permission.ids.first()).ifEmpty { permission.name }
}

@Composable
private fun permissionShortDescription(permission: Permission): String {
    if (permission.isNearbyDevices()) {
        return stringResource(R.string.onboarding_permission_nearby_devices_desc)
    }
    return getPermissionDescription(LocalContext.current, permission.ids.first())
}

private fun permissionIcon(permission: Permission): ImageVector =
    if (permission.isNearbyDevices()) Icons.Filled.Bluetooth else getPermissionIcon(permission.ids.first())

/** Why the study needs [permission], shown under its name on its step. */
@Composable
private fun permissionReason(permission: Permission): String {
    val resId = when (permission.ids.first()) {
        Manifest.permission.POST_NOTIFICATIONS -> R.string.onboarding_permission_reason_notifications
        Manifest.permission.ACCESS_FINE_LOCATION -> R.string.onboarding_permission_reason_location
        Manifest.permission.ACCESS_BACKGROUND_LOCATION ->
            R.string.onboarding_permission_reason_background_location
        Manifest.permission.RECORD_AUDIO -> R.string.onboarding_permission_reason_microphone
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_AUDIO -> R.string.onboarding_permission_reason_media
        Manifest.permission.ACTIVITY_RECOGNITION ->
            R.string.onboarding_permission_reason_activity_recognition
        Manifest.permission.PACKAGE_USAGE_STATS -> R.string.onboarding_permission_reason_usage_stats
        Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS ->
            R.string.onboarding_permission_reason_ignore_battery_optimization
        Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE ->
            R.string.onboarding_permission_reason_notification_listener
        Manifest.permission.BLUETOOTH_SCAN -> R.string.onboarding_permission_reason_nearby_devices
        DataTypes.STEPS.name,
        DataTypes.SLEEP.name,
        DataTypes.EXERCISE.name -> R.string.onboarding_permission_reason_samsung_health
        else -> null
    }
    return resId?.let { stringResource(it) } ?: permissionShortDescription(permission)
}
