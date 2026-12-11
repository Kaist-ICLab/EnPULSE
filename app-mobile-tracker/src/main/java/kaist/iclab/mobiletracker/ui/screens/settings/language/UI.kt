package kaist.iclab.mobiletracker.ui.screens.settings.language

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.RowDivider
import kaist.iclab.mobiletracker.ui.theme.AppColors

/**
 * Language row (Figma "setting/Language"): blue number, language name, check mark when
 * selected, divider below unless [showDivider] is false.
 */
@Composable
fun LanguageItem(
    number: Int,
    languageName: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Text(
            text = number.toString(),
            color = AppColors.PrimaryColor,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(24.dp)
        )
        Text(
            text = languageName,
            color = AppColors.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            modifier = Modifier.weight(1f)
        )
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = stringResource(R.string.settings_language_selected),
                tint = AppColors.PrimaryColor,
                modifier = Modifier.size(DesignTokens.IconSize)
            )
        }
    }
    if (showDivider) RowDivider()
}
