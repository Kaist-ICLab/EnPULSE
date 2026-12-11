package kaist.iclab.mobiletracker.ui.screens.onboarding

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Style constants for the onboarding flow (Figma "Onboarding" section).
 */
object Styles {
    // Page: cards span the screen minus 16dp, text and buttons are inset another 16dp (32dp total).
    val PAGE_HORIZONTAL_PADDING = 16.dp
    val PAGE_VERTICAL_PADDING = 32.dp
    val TEXT_HORIZONTAL_PADDING = 16.dp

    // Spacing between blocks
    val SPACING_TITLE_BODY = 12.dp
    val SPACING_SECTION = 28.dp
    val SPACING_BEFORE_BUTTONS = 24.dp
    val SPACING_ILLUSTRATION_BELOW = 24.dp
    val SPACING_NOTE_BUTTON = 12.dp
    val BUTTON_GAP = 12.dp

    // Primary / secondary button width ratio of the two-button rows (183dp : 101dp)
    const val PRIMARY_BUTTON_WEIGHT = 183f
    const val SECONDARY_BUTTON_WEIGHT = 101f

    // Text
    val TITLE_FONT_SIZE = 24.sp
    val TITLE_LINE_HEIGHT = 32.sp
    val BODY_FONT_SIZE = 14.sp
    val BODY_LINE_HEIGHT = 24.sp
    val HELP_FONT_SIZE = 12.sp
    val ROW_FONT_SIZE = 15.sp
    val ROW_LINE_HEIGHT = 24.sp

    // Permission illustration placeholder
    val ILLUSTRATION_WIDTH = 244.dp
    val ILLUSTRATION_HEIGHT = 177.dp
    val ILLUSTRATION_SHAPE = RoundedCornerShape(12.dp)

    // Campaign list
    val LOGO_SIZE = 56.dp
    val LOGO_SPACING = 16.dp
    val CAMPAIGN_ROW_VERTICAL_PADDING = 14.dp

    // Sensor rows on a permission step
    val SENSOR_ROW_VERTICAL_PADDING = 6.dp
    val ROW_HORIZONTAL_PADDING = 16.dp
    val ROW_ICON_SPACING = 15.dp
}
