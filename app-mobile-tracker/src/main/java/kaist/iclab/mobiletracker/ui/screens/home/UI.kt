package kaist.iclab.mobiletracker.ui.screens.home

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.repository.WatchConnectionStatus
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.PrimaryButton
import kaist.iclab.mobiletracker.ui.components.RowChevron
import kaist.iclab.mobiletracker.ui.components.RowDivider
import kaist.iclab.mobiletracker.ui.components.StatusChip
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.webapp.WebAppActivity
import kaist.iclab.mobiletracker.webapp.WebAppConfig
import kaist.iclab.mobiletracker.webapp.WebAppIconCache
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Tracking Status Card (Figma "Tracking Status Card"): campaign name with the collection status
 * chip, campaign description, campaign period with an elapsed-time progress bar, and the
 * start/stop data collection button.
 *
 * The period row is shown only when both campaign dates are known.
 */
@Composable
fun TrackingStatusCard(
    campaignName: String?,
    campaignDescription: String?,
    startDate: LocalDate?,
    endDate: LocalDate?,
    progress: Float?,
    isCollecting: Boolean,
    onToggleCollection: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Styles.STATUS_CARD_SHAPE)
            .background(AppColors.White)
            .padding(Styles.STATUS_CARD_PADDING),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = campaignName ?: stringResource(R.string.home_campaign_fallback),
                    fontSize = Styles.CAMPAIGN_NAME_FONT_SIZE,
                    lineHeight = Styles.CAMPAIGN_NAME_LINE_HEIGHT,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusChip(
                    label = stringResource(
                        if (isCollecting) R.string.home_status_running else R.string.home_status_stopped
                    ),
                    positive = isCollecting
                )
            }
            if (campaignDescription != null) {
                Text(
                    text = campaignDescription,
                    fontSize = Styles.CAMPAIGN_DESCRIPTION_FONT_SIZE,
                    lineHeight = Styles.CAMPAIGN_DESCRIPTION_LINE_HEIGHT,
                    color = AppColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (startDate != null && endDate != null && progress != null) {
            CampaignPeriod(startDate = startDate, endDate = endDate, progress = progress)
        }

        Spacer(Modifier.height(8.dp))

        PrimaryButton(
            text = stringResource(
                if (isCollecting) R.string.home_stop_collection else R.string.enable_tracker_title
            ),
            onClick = onToggleCollection,
            modifier = Modifier.fillMaxWidth(),
            height = Styles.COLLECTION_BUTTON_HEIGHT,
            fontSize = Styles.COLLECTION_BUTTON_FONT_SIZE,
            containerColor = if (isCollecting) AppColors.ErrorColor else AppColors.PrimaryColor,
            leadingIcon = if (isCollecting) Icons.Filled.Stop else Icons.Filled.PlayArrow
        )
    }
}

/** Campaign start/end dates above a bar filled to the elapsed fraction of the period. */
@Composable
private fun CampaignPeriod(
    startDate: LocalDate,
    endDate: LocalDate,
    progress: Float
) {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = startDate.format(formatter),
                fontSize = Styles.CAMPAIGN_DATE_FONT_SIZE,
                lineHeight = Styles.CAMPAIGN_DATE_LINE_HEIGHT,
                color = AppColors.TextSecondary
            )
            Text(
                text = endDate.format(formatter),
                fontSize = Styles.CAMPAIGN_DATE_FONT_SIZE,
                lineHeight = Styles.CAMPAIGN_DATE_LINE_HEIGHT,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.End
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Styles.PROGRESS_BAR_HEIGHT)
                .clip(Styles.PROGRESS_BAR_SHAPE)
                .background(AppColors.BorderDark)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(Styles.PROGRESS_BAR_SHAPE)
                    .background(AppColors.PrimaryColor)
            )
        }
    }
}

/**
 * "주변 기기" card. Shows the Galaxy Watch only: its paired model name and connection status.
 */
@Composable
fun NearbyDevicesCard(
    watchStatus: WatchConnectionStatus,
    connectedDevices: List<String>,
    modifier: Modifier = Modifier
) {
    val statusLabel = stringResource(
        when (watchStatus) {
            WatchConnectionStatus.CONNECTED -> R.string.home_watch_connected
            WatchConnectionStatus.NOT_INSTALLED -> R.string.home_watch_not_installed
            WatchConnectionStatus.DISCONNECTED -> R.string.home_watch_disconnected
        }
    )
    MenuCard(modifier = modifier) {
        DeviceConnectionRow(
            name = stringResource(R.string.home_watch_status_label),
            model = connectedDevices.firstOrNull()
                ?: stringResource(R.string.home_no_watch_paired),
            statusLabel = statusLabel,
            connected = watchStatus == WatchConnectionStatus.CONNECTED
        )
    }
}

/** Device row (Figma "home/Device Connection"): name and status chip, model name below. */
@Composable
private fun DeviceConnectionRow(
    name: String,
    model: String,
    statusLabel: String,
    connected: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = Styles.DEVICE_ROW_HORIZONTAL_PADDING,
                vertical = Styles.DEVICE_ROW_VERTICAL_PADDING
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = name,
                fontSize = Styles.DEVICE_NAME_FONT_SIZE,
                lineHeight = Styles.DEVICE_NAME_LINE_HEIGHT,
                color = AppColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            StatusChip(label = statusLabel, positive = connected)
        }
        Text(
            text = model,
            fontSize = Styles.DEVICE_MODEL_FONT_SIZE,
            lineHeight = Styles.DEVICE_MODEL_LINE_HEIGHT,
            color = AppColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * "웹앱" card listing the campaign's registered webapps, or an empty-state message.
 */
@Composable
fun WebAppsCard(
    webApps: List<WebAppConfig>,
    onOpenWebApp: (WebAppConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    MenuCard(modifier = modifier) {
        if (webApps.isEmpty()) {
            Text(
                text = stringResource(R.string.web_apps_empty_config),
                fontSize = 13.sp,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Styles.EMPTY_STATE_PADDING)
            )
        } else {
            webApps.forEachIndexed { index, webApp ->
                // key keeps each row's icon state attached to its webapp when the list changes
                key(webApp.id) {
                    WebAppRow(webApp = webApp, onClick = { onOpenWebApp(webApp) })
                }
                if (index < webApps.lastIndex) RowDivider()
            }
        }
    }
}

/**
 * Web app row (Figma "home/Web App"): the webapp's icon (globe fallback), name and URL,
 * an "add to home screen" action when the launcher supports pinned shortcuts, and a chevron.
 */
@Composable
private fun WebAppRow(
    webApp: WebAppConfig,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val isPinSupported = remember { ShortcutManagerCompat.isRequestPinShortcutSupported(context) }
    val iconCache: WebAppIconCache = koinInject()
    val scope = rememberCoroutineScope()

    // Downloaded/decoded icon for this webapp, if it has one set. Falls back to the default
    // Public glyph (below) while loading, on failure, or when no icon is configured.
    var iconBitmap by remember(webApp.iconPath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(webApp.iconPath) {
        iconBitmap = iconCache.getBitmap(webApp.iconPath)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                horizontal = Styles.WEB_APP_ROW_HORIZONTAL_PADDING,
                vertical = Styles.WEB_APP_ROW_VERTICAL_PADDING
            )
    ) {
        val bitmap = iconBitmap
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = webApp.name,
                modifier = Modifier.size(Styles.WEB_APP_ICON_SIZE)
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Public,
                contentDescription = webApp.name,
                modifier = Modifier.size(Styles.WEB_APP_ICON_SIZE),
                tint = AppColors.IconWebApp
            )
        }
        Spacer(Modifier.width(Styles.WEB_APP_ICON_SPACING))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Styles.WEB_APP_TEXT_SPACING)
        ) {
            Text(
                text = webApp.name,
                color = AppColors.TextPrimary,
                fontSize = Styles.WEB_APP_NAME_FONT_SIZE,
                lineHeight = Styles.WEB_APP_NAME_LINE_HEIGHT,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = webApp.url,
                color = AppColors.TextSecondary,
                fontSize = Styles.WEB_APP_URL_FONT_SIZE,
                lineHeight = Styles.WEB_APP_URL_LINE_HEIGHT,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isPinSupported) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(Styles.ADD_TO_HOME_SHAPE)
                    .clickable {
                        scope.launch {
                            // Reuse the row's already-downloaded icon when available.
                            val icon = iconBitmap ?: iconCache.getBitmap(webApp.iconPath)
                            requestPinWebAppShortcut(context, webApp, icon)
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Home,
                    contentDescription = null,
                    modifier = Modifier.size(Styles.ADD_TO_HOME_ICON_SIZE),
                    tint = AppColors.TextSecondary
                )
                Text(
                    text = stringResource(R.string.web_app_add_to_home),
                    fontSize = Styles.ADD_TO_HOME_FONT_SIZE,
                    lineHeight = Styles.ADD_TO_HOME_LINE_HEIGHT,
                    color = AppColors.TextSecondary
                )
            }
        }

        RowChevron()
    }
}

/**
 * Asks the launcher to pin a home-screen shortcut that opens [webApp] in [WebAppActivity].
 *
 * Uses [icon] when available, otherwise the app launcher icon. Uses createWithAdaptiveBitmap
 * (not createWithBitmap): pinned-shortcut icons on API 26+ are expected to be adaptive icons,
 * and some OEM launchers (e.g. Samsung One UI) silently substitute the app's own launcher icon
 * for a plain flat bitmap instead of rendering it.
 */
private fun requestPinWebAppShortcut(context: Context, webApp: WebAppConfig, icon: Bitmap?) {
    val intent = Intent(context, WebAppActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        data = "webapp://${webApp.id}".toUri()
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(WebAppActivity.EXTRA_URL, webApp.url)
        putExtra(WebAppActivity.EXTRA_WEBAPP_ID, webApp.id)
    }
    val shortcutIcon = icon?.let { IconCompat.createWithAdaptiveBitmap(it) }
        ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher)
    val shortcutInfo = ShortcutInfoCompat.Builder(context, "webapp_${webApp.id}")
        .setShortLabel(webApp.name)
        .setLongLabel(webApp.name)
        .setIcon(shortcutIcon)
        .setIntent(intent)
        .build()
    ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
}
