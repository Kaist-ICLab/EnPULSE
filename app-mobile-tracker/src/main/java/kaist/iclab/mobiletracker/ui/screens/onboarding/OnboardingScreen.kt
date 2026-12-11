package kaist.iclab.mobiletracker.ui.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.data.campaign.CampaignData
import kaist.iclab.mobiletracker.helpers.ImageAsset
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.PrimaryButton
import kaist.iclab.mobiletracker.ui.components.RowChevron
import kaist.iclab.mobiletracker.ui.components.RowDivider
import kaist.iclab.mobiletracker.ui.components.SecondaryButton
import kaist.iclab.mobiletracker.ui.components.campaign.PasswordDialog
import kaist.iclab.mobiletracker.ui.components.loading.LoadingOverlay
import kaist.iclab.mobiletracker.ui.components.popup.DialogButtonConfig
import kaist.iclab.mobiletracker.ui.components.popup.PopupDialog
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.utils.AppToast
import kaist.iclab.mobiletracker.viewmodels.onboarding.OnboardingStep
import kaist.iclab.mobiletracker.viewmodels.onboarding.OnboardingViewModel
import kaist.iclab.tracker.permission.Permission
import org.koin.androidx.compose.koinViewModel

/**
 * Onboarding after the first sign-in (Figma "Onboarding"): pick a campaign, confirm joining it
 * (with the campaign password), allow the permissions its sensors need one at a time, review the
 * ones left denied, and set up auto sync. [onOnboardingComplete] is called after the last step.
 */
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel = koinViewModel(),
    onOnboardingComplete: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val permissionStates by viewModel.permissionStates.collectAsState()
    var showPasswordDialog by remember { mutableStateOf(false) }
    // A permission whose instructions are shown before sending the user to its settings page.
    var pendingInstruction by remember { mutableStateOf<Permission?>(null) }

    val errorText = onboardingErrorText(uiState.error)

    LaunchedEffect(uiState.isComplete) {
        if (uiState.isComplete) onOnboardingComplete()
    }

    LaunchedEffect(uiState.error) {
        if (uiState.error != null) AppToast.show(context, errorText ?: return@LaunchedEffect)
    }

    // A permission request leaves the app (system dialog or settings page); the flow moves on once
    // the user is back. Only a resume that follows a pause counts: a newly added observer is sent
    // ON_RESUME right away.
    val lifecycleOwner = LocalLifecycleOwner.current
    val onReturned by rememberUpdatedState(viewModel::onReturnedToApp)
    DisposableEffect(lifecycleOwner) {
        var paused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> paused = true
                Lifecycle.Event.ON_RESUME -> if (paused) {
                    paused = false
                    onReturned()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = viewModel.canGoBack(uiState)) {
        viewModel.back()
    }

    // Permissions with instructions (special access granted in a settings page) explain the
    // settings page first; a missing Samsung Health goes straight to the store instead.
    val askForPermission: (Permission) -> Unit = { permission ->
        if (permission.needsInstructions(permissionStates)) {
            pendingInstruction = permission
        } else {
            viewModel.requestPermission(permission)
        }
    }

    when (uiState.step) {
        OnboardingStep.CAMPAIGN_LIST -> CampaignListStep(
            campaigns = uiState.campaigns,
            isLoading = uiState.isLoading,
            errorText = errorText,
            onSelect = viewModel::selectCampaign,
            onLogout = onLogout
        )

        OnboardingStep.CONFIRM -> uiState.selectedCampaign?.let { campaign ->
            ConfirmStep(
                campaign = campaign,
                enabled = !uiState.isLoading && !showPasswordDialog,
                onJoin = { showPasswordDialog = true },
                onCancel = viewModel::cancelConfirm
            )
        }

        OnboardingStep.PERMISSION -> uiState.permissionSteps.getOrNull(uiState.permissionIndex)
            ?.let { step ->
                key(uiState.permissionIndex) {
                    PermissionStep(
                        step = step,
                        permissionStates = permissionStates,
                        onAllow = askForPermission,
                        onGranted = viewModel::onReturnedToApp,
                        onSkip = viewModel::nextPermission
                    )
                }
            }

        OnboardingStep.DENIED_SUMMARY -> DeniedPermissionsStep(
            denied = viewModel.deniedPermissions(permissionStates),
            permissionStates = permissionStates,
            onRequest = askForPermission,
            onConfirm = viewModel::confirmDenied
        )

        OnboardingStep.SYNC -> SyncStep(onConfirm = viewModel::finish)
    }

    LoadingOverlay(isLoading = uiState.isLoading && uiState.step == OnboardingStep.CONFIRM)

    val selectedCampaign = uiState.selectedCampaign
    if (showPasswordDialog && selectedCampaign != null) {
        PasswordDialog(
            campaignName = selectedCampaign.name,
            onDismiss = { showPasswordDialog = false },
            onVerify = { password -> viewModel.joinCampaign(password) },
            onSuccess = {
                showPasswordDialog = false
                viewModel.onJoined()
            }
        )
    }

    pendingInstruction?.let { permission ->
        PopupDialog(
            title = stringResource(R.string.permission_instruction_title),
            content = {
                Text(
                    text = stringResource(permission.instructionResId!!),
                    color = AppColors.TextSecondary,
                    fontSize = Styles.BODY_FONT_SIZE
                )
            },
            primaryButton = DialogButtonConfig(
                text = stringResource(R.string.ok),
                onClick = {
                    pendingInstruction = null
                    viewModel.requestPermission(permission)
                }
            ),
            secondaryButton = DialogButtonConfig(
                text = stringResource(R.string.cancel),
                onClick = { pendingInstruction = null },
                isPrimary = false
            ),
            onDismiss = { pendingInstruction = null }
        )
    }
}

/** Localized text for the view model's error keys; other errors are shown as they are. */
@Composable
private fun onboardingErrorText(error: String?): String? = when (error) {
    null -> null
    "turn_off_data_collection_first" -> stringResource(R.string.turn_off_data_collection_first)
    "error_server_unreachable" -> stringResource(R.string.error_server_unreachable)
    "error_generic" -> stringResource(R.string.error_generic)
    else -> error
}

// region Layout building blocks

/**
 * One onboarding page: content centered vertically on the screen color, scrolling when it does
 * not fit. Cards use the full [Styles.PAGE_HORIZONTAL_PADDING] width; text and buttons add
 * [Styles.TEXT_HORIZONTAL_PADDING] themselves.
 */
@Composable
internal fun OnboardingPage(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        val minHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = minHeight)
                .padding(
                    horizontal = Styles.PAGE_HORIZONTAL_PADDING,
                    vertical = Styles.PAGE_VERTICAL_PADDING
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content
        )
    }
}

/** 24sp bold centered page title. */
@Composable
internal fun OnboardingTitle(text: String) {
    Text(
        text = text,
        fontSize = Styles.TITLE_FONT_SIZE,
        lineHeight = Styles.TITLE_LINE_HEIGHT,
        fontWeight = FontWeight.Bold,
        color = AppColors.TextPrimary,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Styles.TEXT_HORIZONTAL_PADDING)
    )
}

/** 14sp centered body text. */
@Composable
internal fun OnboardingBody(text: String, color: Color = AppColors.TextPrimary) {
    Text(
        text = text,
        fontSize = Styles.BODY_FONT_SIZE,
        lineHeight = Styles.BODY_LINE_HEIGHT,
        color = color,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Styles.TEXT_HORIZONTAL_PADDING)
    )
}

/** Primary button with an outlined one to its right (Figma 참여/취소, 허용/나중에). */
@Composable
internal fun OnboardingButtonPair(
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Styles.TEXT_HORIZONTAL_PADDING),
        horizontalArrangement = Arrangement.spacedBy(Styles.BUTTON_GAP)
    ) {
        PrimaryButton(
            text = primaryText,
            onClick = onPrimary,
            enabled = enabled,
            modifier = Modifier.weight(Styles.PRIMARY_BUTTON_WEIGHT)
        )
        SecondaryButton(
            text = secondaryText,
            onClick = onSecondary,
            enabled = enabled,
            modifier = Modifier.weight(Styles.SECONDARY_BUTTON_WEIGHT)
        )
    }
}

/** Full-width primary button (Figma "Big Button" 확인). */
@Composable
internal fun OnboardingConfirmButton(text: String, onClick: () -> Unit) {
    PrimaryButton(
        text = text,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Styles.TEXT_HORIZONTAL_PADDING)
    )
}

// endregion

/** Campaign picker, shown before the confirmation when the server offers several campaigns. */
@Composable
private fun CampaignListStep(
    campaigns: List<CampaignData>,
    isLoading: Boolean,
    errorText: String?,
    onSelect: (CampaignData) -> Unit,
    onLogout: () -> Unit
) {
    OnboardingPage {
        ImageAsset(
            assetPath = "icon.png",
            contentDescription = stringResource(R.string.mobile_tracker_logo),
            modifier = Modifier.size(Styles.LOGO_SIZE)
        )
        Spacer(Modifier.height(Styles.LOGO_SPACING))
        OnboardingTitle(stringResource(R.string.onboarding_welcome))
        Spacer(Modifier.height(Styles.SPACING_TITLE_BODY))
        OnboardingBody(
            text = stringResource(R.string.onboarding_description),
            color = AppColors.TextSecondary
        )
        Spacer(Modifier.height(Styles.SPACING_SECTION))

        MenuCard {
            when {
                isLoading -> CampaignListMessage(stringResource(R.string.onboarding_loading))
                campaigns.isEmpty() -> CampaignListMessage(
                    text = errorText ?: stringResource(R.string.onboarding_no_campaigns),
                    color = if (errorText != null) AppColors.ErrorColor else AppColors.TextSecondary
                )
                else -> campaigns.forEachIndexed { index, campaign ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(campaign) }
                            .padding(
                                horizontal = Styles.ROW_HORIZONTAL_PADDING,
                                vertical = Styles.CAMPAIGN_ROW_VERTICAL_PADDING
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = campaign.name,
                            fontSize = Styles.ROW_FONT_SIZE,
                            lineHeight = Styles.ROW_LINE_HEIGHT,
                            color = AppColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        RowChevron()
                    }
                    if (index < campaigns.lastIndex) RowDivider()
                }
            }
        }

        Spacer(Modifier.height(Styles.SPACING_BEFORE_BUTTONS))
        Text(
            text = stringResource(R.string.onboarding_help_text_config),
            fontSize = Styles.HELP_FONT_SIZE,
            color = AppColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Styles.TEXT_HORIZONTAL_PADDING)
        )
        TextButton(onClick = onLogout) {
            Text(
                text = stringResource(R.string.logout_title),
                fontSize = Styles.BODY_FONT_SIZE,
                color = AppColors.TextSecondary
            )
        }
    }
}

@Composable
private fun CampaignListMessage(text: String, color: Color = AppColors.TextSecondary) {
    Text(
        text = text,
        fontSize = Styles.BODY_FONT_SIZE,
        color = color,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(Styles.ROW_HORIZONTAL_PADDING)
    )
}

/** Figma "Onboarding - check" (14:1040): join the chosen campaign or go back to the list. */
@Composable
private fun ConfirmStep(
    campaign: CampaignData,
    enabled: Boolean,
    onJoin: () -> Unit,
    onCancel: () -> Unit
) {
    OnboardingPage {
        OnboardingTitle(stringResource(R.string.onboarding_confirm_title, campaign.name))
        val description = campaign.description
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(Styles.SPACING_TITLE_BODY))
            OnboardingBody(text = description, color = AppColors.TextSecondary)
        }
        Spacer(Modifier.height(Styles.PAGE_VERTICAL_PADDING))
        OnboardingButtonPair(
            primaryText = stringResource(R.string.onboarding_confirm_join),
            onPrimary = onJoin,
            secondaryText = stringResource(R.string.cancel),
            onSecondary = onCancel,
            enabled = enabled
        )
    }
}
