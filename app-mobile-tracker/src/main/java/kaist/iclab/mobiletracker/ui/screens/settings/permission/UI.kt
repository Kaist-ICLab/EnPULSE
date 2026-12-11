package kaist.iclab.mobiletracker.ui.screens.settings.permission

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kaist.iclab.mobiletracker.ui.components.IconMenuRow
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.tracker.permission.Permission
import kaist.iclab.tracker.permission.PermissionState

/**
 * One permission row (Figma "setting/Icon Menu"): tinted icon, name, colored status,
 * description and a chevron. Unsupported rows stay clickable so the caller can explain why
 * nothing happens.
 *
 * @param showDivider draws the row divider below, for every row but the last in a card.
 */
@Composable
fun PermissionCard(
    modifier: Modifier = Modifier,
    permission: Permission,
    permissionState: PermissionState,
    onRequest: () -> Unit,
    showDivider: Boolean = false
) {
    val context = LocalContext.current
    // Name, description and icon come from the first permission ID of the group.
    val permissionId = permission.ids.first()

    IconMenuRow(
        title = getPermissionName(context, permissionId),
        icon = getPermissionIcon(permissionId),
        iconTint = AppColors.getPermissionColor(permission.name),
        modifier = modifier,
        status = getPermissionStatusText(context, permissionState),
        statusColor = getPermissionStatusColor(permissionState),
        description = getPermissionDescription(context, permissionId).ifEmpty { null },
        showDivider = showDivider,
        onClick = onRequest
    )
}
