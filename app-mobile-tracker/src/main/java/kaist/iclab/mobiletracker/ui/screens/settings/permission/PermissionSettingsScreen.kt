package kaist.iclab.mobiletracker.ui.screens.settings.permission

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.ScreenDescription
import kaist.iclab.mobiletracker.ui.components.popup.DialogButtonConfig
import kaist.iclab.mobiletracker.ui.components.popup.PopupDialog
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.utils.AppToast
import kaist.iclab.mobiletracker.viewmodels.settings.SettingsViewModel
import kaist.iclab.tracker.permission.AndroidPermissionManager
import kaist.iclab.tracker.permission.Permission
import kaist.iclab.tracker.permission.PermissionState
import kaist.iclab.tracker.permission.getPermissionState
import kaist.iclab.tracker.sensor.controller.ControllerState
import org.koin.androidx.compose.koinViewModel

/**
 * Permission settings screen
 * Displays all supported permissions with their current state and allows requesting them
 */
@Composable
fun PermissionSettingsScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    permissionManager: AndroidPermissionManager,
    settingsViewModel: SettingsViewModel = koinViewModel()
) {
    val context = LocalContext.current
    // Rows for permissions this app doesn't declare (e.g. a service removed from its manifest)
    // could never be granted, so they are not shown.
    val permissions = remember(permissionManager) {
        Permission.supportedPermissions.filter { p -> p.ids.all(permissionManager::isDeclared) }
    }
    val allPermissionIds = permissions.flatMap { it.ids.toList() }
    val permissionStateMap = permissionManager.getPermissionFlow(allPermissionIds.toTypedArray())
        .collectAsState().value
    val controllerState = settingsViewModel.controllerState.collectAsState().value
    val isCollecting = controllerState.flag == ControllerState.FLAG.RUNNING

    // State for Instruction Dialog
    var pendingPermissionForInstruction by remember { mutableStateOf<Permission?>(null) }

    val handlePermissionRequest: (Permission, PermissionState) -> Unit = { permission, state ->
        when (state) {
            PermissionState.GRANTED, PermissionState.PERMANENTLY_DENIED -> {
                // Open settings to allow user to revoke/change permission or for permanently denied
                permissionManager.openPermissionSettings(permission.ids.first())
            }

            else -> permissionManager.request(permission.ids)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(
            title = stringResource(R.string.menu_permission),
            onBack = { navController.popBackStack() }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DesignTokens.ScreenPadding)
                .padding(bottom = DesignTokens.ScreenPadding)
        ) {
            ScreenDescription(text = stringResource(R.string.permission_screen_description))
            Spacer(Modifier.height(4.dp))

            MenuCard {
                permissions.forEachIndexed { index, permission ->
                    val permissionAggregatedState =
                        permission.getPermissionState(permissionStateMap)

                    PermissionCard(
                        permission = permission,
                        permissionState = permissionAggregatedState,
                        showDivider = index < permissions.lastIndex,
                        onRequest = {
                            if (permissionAggregatedState == PermissionState.UNSUPPORTED) {
                                // Nothing to grant on this device, so no instructions or request.
                                AppToast.show(context, R.string.permission_unsupported_toast)
                            } else if (isCollecting) {
                                // Show toast if trying to change permission while collecting
                                AppToast.show(context, R.string.turn_off_data_collection_first)
                            } else {
                                // Allow permission request if not collecting
                                // The instructions are for the grant screen; a missing app goes to the Play Store first.
                                if (permission.instructionResId != null &&
                                    permissionAggregatedState != PermissionState.GRANTED &&
                                    permissionAggregatedState != PermissionState.APP_NOT_INSTALLED
                                ) {
                                    pendingPermissionForInstruction = permission
                                } else {
                                    handlePermissionRequest(
                                        permission,
                                        permissionAggregatedState
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    pendingPermissionForInstruction?.let { permission ->
        PopupDialog(
            title = stringResource(R.string.permission_instruction_title),
            content = {
                Text(
                    text = stringResource(permission.instructionResId!!),
                    color = AppColors.TextSecondary,
                    fontSize = 14.sp
                )
            },
            primaryButton = DialogButtonConfig(
                text = stringResource(R.string.ok),
                onClick = {
                    val state = permission.getPermissionState(permissionStateMap)
                    pendingPermissionForInstruction = null
                    handlePermissionRequest(permission, state)
                }
            ),
            secondaryButton = DialogButtonConfig(
                text = stringResource(R.string.cancel),
                onClick = {
                    pendingPermissionForInstruction = null
                },
                isPrimary = false
            ),
            onDismiss = {
                pendingPermissionForInstruction = null
            }
        )
    }
}
