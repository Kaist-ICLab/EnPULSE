package kaist.iclab.mobiletracker.ui.screens.home

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Home screen style constants (Figma "홈 (Home)").
 */
object Styles {
    // Layout
    val SCREEN_HORIZONTAL_PADDING = 16.dp
    val SECTION_SPACING = 8.dp
    val BOTTOM_PADDING = 16.dp

    // Tracking Status Card
    val STATUS_CARD_SHAPE = RoundedCornerShape(16.dp)
    val STATUS_CARD_PADDING = 14.dp
    val CAMPAIGN_NAME_FONT_SIZE = 14.sp
    val CAMPAIGN_NAME_LINE_HEIGHT = 24.sp
    val CAMPAIGN_DESCRIPTION_FONT_SIZE = 10.sp
    val CAMPAIGN_DESCRIPTION_LINE_HEIGHT = 13.sp
    val CAMPAIGN_DATE_FONT_SIZE = 10.sp
    val CAMPAIGN_DATE_LINE_HEIGHT = 15.sp
    val PROGRESS_BAR_HEIGHT = 10.dp
    val PROGRESS_BAR_SHAPE = RoundedCornerShape(8.dp)
    val COLLECTION_BUTTON_HEIGHT = 29.dp
    val COLLECTION_BUTTON_FONT_SIZE = 12.sp

    // Device row (Figma "home/Device Connection")
    val DEVICE_ROW_HORIZONTAL_PADDING = 15.dp
    val DEVICE_ROW_VERTICAL_PADDING = 8.dp
    val DEVICE_NAME_FONT_SIZE = 13.sp
    val DEVICE_NAME_LINE_HEIGHT = 21.sp
    val DEVICE_MODEL_FONT_SIZE = 10.sp
    val DEVICE_MODEL_LINE_HEIGHT = 14.sp

    // Web app row (Figma "home/Web App")
    val WEB_APP_ROW_HORIZONTAL_PADDING = 16.dp
    val WEB_APP_ROW_VERTICAL_PADDING = 12.dp
    val WEB_APP_ICON_SIZE = 24.dp
    val WEB_APP_ICON_SPACING = 12.dp
    val WEB_APP_NAME_FONT_SIZE = 13.sp
    val WEB_APP_NAME_LINE_HEIGHT = 18.sp
    val WEB_APP_URL_FONT_SIZE = 10.sp
    val WEB_APP_URL_LINE_HEIGHT = 15.sp
    val WEB_APP_TEXT_SPACING = 2.dp
    val ADD_TO_HOME_ICON_SIZE = 18.dp
    val ADD_TO_HOME_FONT_SIZE = 10.sp
    val ADD_TO_HOME_LINE_HEIGHT = 16.sp
    val ADD_TO_HOME_SHAPE = RoundedCornerShape(4.dp)
    val EMPTY_STATE_PADDING = 24.dp
}
