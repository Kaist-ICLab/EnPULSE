package kaist.iclab.mobiletracker.ui.screens.settings.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.navigation.Screen
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.IconMenuRow
import kaist.iclab.mobiletracker.ui.components.RowChevron
import kaist.iclab.mobiletracker.ui.components.logout.LogoutDialog
import kaist.iclab.mobiletracker.ui.components.popup.DialogButtonConfig
import kaist.iclab.mobiletracker.ui.components.popup.PopupDialog
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.utils.AppToast
import kaist.iclab.mobiletracker.viewmodels.auth.AuthViewModel
import kaist.iclab.mobiletracker.viewmodels.settings.AccountSettingsUiEvent
import kaist.iclab.mobiletracker.viewmodels.settings.AccountSettingsViewModel
import org.koin.androidx.compose.koinViewModel

/** Corner radius of the campaign card (Figma "Campaign Card"). */
private val CampaignCardShape = RoundedCornerShape(20.dp)

/**
 * Account and campaign screen (Figma "계정"): user name, sign-out pill, email row, then a card
 * with the joined campaign and the reload-config action.
 */
@Composable
fun AccountSettingsScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    authViewModel: AuthViewModel = koinViewModel(),
    accountSettingsViewModel: AccountSettingsViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val userState by authViewModel.userState.collectAsState()

    val selectedCampaignName by accountSettingsViewModel.selectedCampaignName.collectAsState()

    // Data collection running state from ViewModel
    val isDataCollectionRunning by accountSettingsViewModel.isDataCollectionRunning.collectAsState()

    var showLogoutDialog by remember { mutableStateOf(false) }
    var showReloadDialog by remember { mutableStateOf(false) }

    val isReloadingConfig by accountSettingsViewModel.isReloadingConfig.collectAsState()

    // Collect one-shot UI events (toasts) from the ViewModel
    LaunchedEffect(Unit) {
        accountSettingsViewModel.uiEvent.collect { event ->
            when (event) {
                is AccountSettingsUiEvent.ShowToast ->
                    AppToast.show(context, event.messageResId)
            }
        }
    }

    // Logout confirmation dialog
    if (showLogoutDialog) {
        LogoutDialog(
            onDismiss = { showLogoutDialog = false },
            onConfirm = {
                authViewModel.logout()
                showLogoutDialog = false
            }
        )
    }

    // Reload Config Dialog
    if (showReloadDialog) {
        PopupDialog(
            title = stringResource(R.string.reload_config_dialog_title),
            content = {
                Text(
                    text = stringResource(R.string.reload_config_dialog_message),
                    fontSize = 14.sp,
                    color = AppColors.NavigationBarUnselected,
                    textAlign = TextAlign.Start
                )
            },
            primaryButton = DialogButtonConfig(
                text = stringResource(R.string.logout_confirm),
                onClick = {
                    accountSettingsViewModel.reloadConfig()
                    showReloadDialog = false
                },
            ),
            secondaryButton = DialogButtonConfig(
                text = stringResource(R.string.logout_close),
                onClick = { showReloadDialog = false },
                isPrimary = false
            ),
            onDismiss = {
                if (!isReloadingConfig) showReloadDialog = false
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(
            title = stringResource(R.string.menu_account),
            onBack = { navController.popBackStack() }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 32.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = userState.user?.name ?: stringResource(R.string.unknown),
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 32.sp,
                color = AppColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(16.dp))

            // Sign-out pill (Figma "Sign Out Button")
            Button(
                onClick = {
                    // If user skipped login (not logged in and no user), just navigate to login
                    if (!userState.isLoggedIn && userState.user == null) {
                        navController.navigate(Screen.Login.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    } else if (isDataCollectionRunning) {
                        AppToast.show(context, R.string.turn_off_data_collection_first)
                    } else {
                        showLogoutDialog = true
                    }
                },
                modifier = Modifier
                    .height(40.dp)
                    .widthIn(min = 108.dp),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.BorderLight,
                    contentColor = AppColors.TextPrimary
                )
            ) {
                Text(
                    text = stringResource(R.string.sign_out),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // User information
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .padding(horizontal = 16.dp)
            ) {
                InfoRow(
                    label = stringResource(R.string.email_label),
                    value = userState.user?.email ?: stringResource(R.string.no_email)
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Campaign card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .clip(CampaignCardShape)
                    .background(AppColors.White)
            ) {
                // Read-only summary: participants can't switch or leave their campaign in the
                // app, but can open the campaign details (active sensors).
                val hasCampaign = selectedCampaignName != null
                IconMenuRow(
                    title = stringResource(R.string.menu_campaign),
                    icon = Icons.AutoMirrored.Filled.Assignment,
                    iconTint = AppColors.PrimaryColor,
                    status = selectedCampaignName
                        ?: stringResource(R.string.campaign_no_campaign_joined),
                    statusColor = if (hasCampaign) AppColors.PrimaryColor else AppColors.TextSecondary,
                    showDivider = hasCampaign,
                    onClick = if (hasCampaign) {
                        { navController.navigate(Screen.Campaign.route) }
                    } else null,
                    trailing = { if (hasCampaign) RowChevron() }
                )

                if (hasCampaign) {
                    val reloadEnabled = !isDataCollectionRunning && !isReloadingConfig
                    IconMenuRow(
                        title = stringResource(R.string.menu_reload_config),
                        icon = Icons.Filled.Refresh,
                        iconTint = AppColors.PrimaryColor,
                        description = stringResource(R.string.menu_reload_config_desc),
                        showDivider = false,
                        modifier = Modifier.alpha(if (reloadEnabled) 1f else 0.6f),
                        onClick = {
                            if (isDataCollectionRunning) {
                                AppToast.show(context, R.string.turn_off_data_collection_first)
                            } else {
                                showReloadDialog = true
                            }
                        },
                        trailing = { if (reloadEnabled) RowChevron() }
                    )
                }
            }
        }
    }
}

/** Figma "Info Row": 14sp gray label and 14sp value on one line, 12dp vertical padding. */
@Composable
private fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            lineHeight = 24.sp,
            color = AppColors.TextSecondary
        )
        Text(
            text = value,
            fontSize = 14.sp,
            lineHeight = 24.sp,
            color = AppColors.TextPrimary
        )
    }
}
