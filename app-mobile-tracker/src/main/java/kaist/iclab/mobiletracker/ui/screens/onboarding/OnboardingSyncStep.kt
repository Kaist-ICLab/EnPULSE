package kaist.iclab.mobiletracker.ui.screens.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kaist.iclab.mobiletracker.Constants
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.services.SyncTimestampService
import kaist.iclab.mobiletracker.ui.components.IconMenuRow
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.SectionTitle
import kaist.iclab.mobiletracker.ui.components.popup.DialogButtonConfig
import kaist.iclab.mobiletracker.ui.components.popup.PopupDialog
import kaist.iclab.mobiletracker.ui.theme.AppColors
import org.koin.compose.koinInject

/** Auto sync intervals offered, with their labels (same options as the sync settings screen). */
private val intervalOptions = listOf(
    Constants.AutoSync.INTERVAL_NONE to R.string.sync_interval_option_none,
    Constants.AutoSync.INTERVAL_5_MIN to R.string.sync_interval_option_5_min,
    Constants.AutoSync.INTERVAL_30_MIN to R.string.sync_interval_option_30_min,
    Constants.AutoSync.INTERVAL_60_MIN to R.string.sync_interval_option_60_min,
    Constants.AutoSync.INTERVAL_2_HOUR to R.string.sync_interval_option_2_hour,
    Constants.AutoSync.INTERVAL_6_HOUR to R.string.sync_interval_option_6_hour,
    Constants.AutoSync.INTERVAL_12_HOUR to R.string.sync_interval_option_12_hour
)

/** Networks auto sync may use, with their labels. */
private val networkOptions = listOf(
    Constants.AutoSync.NETWORK_WIFI_MOBILE to R.string.sync_network_option_all,
    Constants.AutoSync.NETWORK_WIFI_ONLY to R.string.sync_network_option_wifi_only,
    Constants.AutoSync.NETWORK_MOBILE_ONLY to R.string.sync_network_option_mobile_only
)

/**
 * Figma "Onboarding - check" (26:2015): phone-to-server auto sync interval and network, stored
 * through [SyncTimestampService] like the sync settings screen. Each change is saved right away.
 */
@Composable
internal fun SyncStep(
    onConfirm: () -> Unit,
    syncTimestampService: SyncTimestampService = koinInject()
) {
    var intervalMs by remember { mutableLongStateOf(syncTimestampService.getAutoSyncIntervalMs()) }
    var networkMode by remember { mutableIntStateOf(syncTimestampService.getAutoSyncNetworkMode()) }
    var showIntervalDialog by remember { mutableStateOf(false) }
    var showNetworkDialog by remember { mutableStateOf(false) }

    OnboardingPage {
        OnboardingTitle(stringResource(R.string.onboarding_sync_title))
        Spacer(Modifier.height(Styles.SPACING_TITLE_BODY))
        OnboardingBody(stringResource(R.string.onboarding_sync_description))
        Spacer(Modifier.height(Styles.SPACING_SECTION))

        SectionTitle(
            text = stringResource(R.string.onboarding_sync_phone_to_server),
            modifier = Modifier.fillMaxWidth()
        )
        MenuCard {
            IconMenuRow(
                title = stringResource(R.string.sync_interval_title),
                icon = Icons.Filled.Schedule,
                iconTint = AppColors.PrimaryColor,
                status = stringResource(labelFor(intervalOptions, intervalMs)),
                onClick = { showIntervalDialog = true }
            )
            IconMenuRow(
                title = stringResource(R.string.onboarding_sync_network_title),
                icon = Icons.Filled.NetworkCheck,
                iconTint = AppColors.PrimaryColor,
                status = stringResource(labelFor(networkOptions, networkMode)),
                showDivider = false,
                onClick = { showNetworkDialog = true }
            )
        }

        Spacer(Modifier.height(Styles.SPACING_SECTION))
        OnboardingBody(stringResource(R.string.onboarding_sync_note))
        Spacer(Modifier.height(Styles.SPACING_NOTE_BUTTON))
        OnboardingConfirmButton(text = stringResource(R.string.ok), onClick = onConfirm)
    }

    if (showIntervalDialog) {
        OptionDialog(
            title = stringResource(R.string.sync_interval_title),
            options = intervalOptions,
            selected = intervalMs,
            onDismiss = { showIntervalDialog = false },
            onSelect = {
                intervalMs = it
                syncTimestampService.setAutoSyncIntervalMs(it)
            }
        )
    }

    if (showNetworkDialog) {
        OptionDialog(
            title = stringResource(R.string.onboarding_sync_network_title),
            options = networkOptions,
            selected = networkMode,
            onDismiss = { showNetworkDialog = false },
            onSelect = {
                networkMode = it
                syncTimestampService.setAutoSyncNetworkMode(it)
            }
        )
    }
}

/** The label of [value] in [options], or of the first option (the default) when unknown. */
@StringRes
private fun <T> labelFor(options: List<Pair<T, Int>>, value: T): Int =
    (options.firstOrNull { it.first == value } ?: options.first()).second

/** Radio list of [options]; [onSelect] gets the choice when it is confirmed. */
@Composable
private fun <T> OptionDialog(
    title: String,
    options: List<Pair<T, Int>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit
) {
    var choice by remember { mutableStateOf(selected) }

    PopupDialog(
        title = title,
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEach { (value, labelRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = choice == value,
                                onClick = { choice = value },
                                role = Role.RadioButton
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = choice == value,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = AppColors.PrimaryColor)
                        )
                        Text(
                            text = stringResource(labelRes),
                            fontSize = Styles.BODY_FONT_SIZE,
                            color = AppColors.TextPrimary
                        )
                    }
                }
            }
        },
        primaryButton = DialogButtonConfig(
            text = stringResource(R.string.campaign_dialog_select),
            onClick = {
                onSelect(choice)
                onDismiss()
            }
        ),
        secondaryButton = DialogButtonConfig(
            text = stringResource(R.string.cancel),
            onClick = onDismiss,
            isPrimary = false
        ),
        onDismiss = onDismiss
    )
}
