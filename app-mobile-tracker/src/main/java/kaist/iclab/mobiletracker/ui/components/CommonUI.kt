package kaist.iclab.mobiletracker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.toggle.Toggle
import kaist.iclab.mobiletracker.ui.theme.AppColors

/**
 * Shared building blocks of the app's design system (Figma "EnPULSE" file).
 *
 * Screens are laid out as: [AppHeader] on the [AppColors.Background] screen color, then
 * content with [DesignTokens.ScreenPadding] on each side, grouping rows into [MenuCard]s under
 * [SectionTitle]s.
 */
object DesignTokens {
    val ScreenPadding = 16.dp
    val CardSpacing = 12.dp
    val CardShape = RoundedCornerShape(12.dp)
    val ButtonShape = RoundedCornerShape(8.dp)
    val ButtonHeight = 48.dp
    val DividerInset = 15.dp
    val IconSize = 24.dp
}

/**
 * Screen header (Figma "Header"): 64dp tall, 22sp bold title, optional back arrow.
 *
 * @param onBack shows the back arrow when non-null.
 * @param actions optional trailing content, end-aligned.
 */
@Composable
fun AppHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(top = 4.dp, start = if (onBack != null) 4.dp else 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = AppColors.TextPrimary
                )
            }
        }
        Text(
            text = title,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            color = AppColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        actions()
    }
}

/** Gray screen-level description under a header (14sp, 24 line height). */
@Composable
fun ScreenDescription(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 14.sp,
        lineHeight = 24.sp,
        color = AppColors.TextSecondary,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    )
}

/** Section title above a card (16sp bold, 4dp below). */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        color = AppColors.TextPrimary,
        modifier = modifier.padding(bottom = 4.dp)
    )
}

/** White rounded container that groups rows (Figma "Menu Card" / "Container"). */
@Composable
fun MenuCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(DesignTokens.CardShape)
            .background(AppColors.White),
        content = content
    )
}

/** Hairline divider between rows of a [MenuCard], inset 15dp on each side. */
@Composable
fun RowDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = DesignTokens.DividerInset),
        thickness = 1.dp,
        color = AppColors.BorderDark
    )
}

/** Gray chevron used at the end of navigable rows. */
@Composable
fun RowChevron() {
    Icon(
        imageVector = Icons.Filled.ChevronRight,
        contentDescription = null,
        tint = AppColors.TextSecondary,
        modifier = Modifier.size(DesignTokens.IconSize)
    )
}

/**
 * Settings menu row (Figma "setting/Menu"): 24dp tinted icon, 15sp title, chevron,
 * divider below unless [showDivider] is false.
 */
@Composable
fun AppMenuItem(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    showDivider: Boolean = true,
    iconTint: Color = AppColors.PrimaryColor,
    trailingContent: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(DesignTokens.IconSize)
        )
        Text(
            text = title,
            color = AppColors.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            modifier = Modifier.weight(1f)
        )
        trailingContent?.invoke() ?: RowChevron()
    }
    if (showDivider) RowDivider()
}

/**
 * Detailed row (Figma "setting/Icon Menu"): tinted icon, 15sp title, optional 13sp status in
 * [statusColor], optional 12sp gray description, then [trailing] (a chevron by default, or e.g.
 * a [Toggle]). Used by permission, sync and sensor rows.
 */
@Composable
fun IconMenuRow(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    status: String? = null,
    statusColor: Color = AppColors.PrimaryColor,
    description: String? = null,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = { RowChevron() }
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(DesignTokens.IconSize)
        )
        Spacer(Modifier.width(15.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                color = AppColors.TextPrimary,
                modifier = Modifier.padding(top = 3.dp)
            )
            if (status != null) {
                Text(
                    text = status,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    color = statusColor,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
            if (description != null) {
                Text(
                    text = description,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(top = 3.dp, bottom = 3.dp)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
    if (showDivider) RowDivider()
}

/** Status pill (Figma "Status Chip"): 11sp bold on a tinted background. */
@Composable
fun StatusChip(
    label: String,
    positive: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (positive) AppColors.StatusRunningBackground else AppColors.StatusStoppedBackground)
            .padding(horizontal = 10.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (positive) AppColors.StatusRunningText else AppColors.StatusStoppedText
        )
    }
}

/** Filled primary button (Figma "Big Button"): 48dp, 8dp corners, 16sp medium. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = DesignTokens.ButtonHeight,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
    containerColor: Color = AppColors.PrimaryColor,
    leadingIcon: ImageVector? = null
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = DesignTokens.ButtonShape,
        contentPadding = PaddingValues(horizontal = 16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = AppColors.White,
            disabledContainerColor = AppColors.BorderLight,
            disabledContentColor = AppColors.TextSecondary
        )
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text = text, fontSize = fontSize, fontWeight = FontWeight.Medium)
    }
}

/** Outlined secondary button (Figma "취소" / "나중에"): gray border, dark text. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = DesignTokens.ButtonHeight
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = DesignTokens.ButtonShape,
        contentPadding = PaddingValues(horizontal = 16.dp),
        border = BorderStroke(1.dp, AppColors.TextSecondary),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextOnOutlined)
    ) {
        Text(text = text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Centered full-screen message used by tabs that have no design yet.
 */
@Composable
fun ComingSoonScreen(
    title: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(title = title)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.coming_soon),
                fontSize = 14.sp,
                lineHeight = 24.sp,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
