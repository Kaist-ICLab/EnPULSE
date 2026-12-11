package kaist.iclab.mobiletracker.ui.screens.login

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Login and change-password style constants (Figma "Login" 14:1017, "비밀번호 변경" 21:1328).
 */
object Styles {
    // Settings menu button at the top-right corner
    val SETTINGS_BUTTON_PADDING = 16.dp

    // Main content
    val CONTENT_PADDING = 32.dp
    val CONTENT_SPACING = 32.dp
    val FORM_FIELD_SPACING = 12.dp

    // Logo and title
    val LOGO_SIZE = 56.dp
    val LOGO_TITLE_SPACING = 16.dp
    val TITLE_FONT_SIZE = 24.sp
    val TITLE_LINE_HEIGHT = 32.sp

    // Body text (descriptions, errors, text buttons)
    val BODY_FONT_SIZE = 14.sp
    val BODY_LINE_HEIGHT = 24.sp

    // The change-password button is taller than the login one in the design.
    val CHANGE_PASSWORD_BUTTON_HEIGHT = 56.dp
}
