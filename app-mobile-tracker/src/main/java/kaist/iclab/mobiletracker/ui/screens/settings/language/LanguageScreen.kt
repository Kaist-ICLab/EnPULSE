package kaist.iclab.mobiletracker.ui.screens.settings.language

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.helpers.LanguageHelper
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.theme.AppColors

private val LANGUAGE_CODES = listOf("en", "ko")

/**
 * Language settings screen (Figma "언어"): one card listing the app languages.
 */
@Composable
fun LanguageScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    onLanguageChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val languageHelper = LanguageHelper(context)
    var selectedLanguage by remember { mutableStateOf(languageHelper.getLanguage()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(
            title = stringResource(R.string.menu_language),
            onBack = { navController.popBackStack() }
        )

        MenuCard(
            modifier = Modifier
                .padding(horizontal = DesignTokens.ScreenPadding)
                .padding(bottom = DesignTokens.ScreenPadding)
        ) {
            LANGUAGE_CODES.forEachIndexed { index, languageCode ->
                val isSelected = selectedLanguage == languageCode
                LanguageItem(
                    number = index + 1,
                    languageName = when (languageCode) {
                        "en" -> stringResource(R.string.language_english_full)
                        "ko" -> stringResource(R.string.language_korean_full)
                        else -> ""
                    },
                    isSelected = isSelected,
                    showDivider = index < LANGUAGE_CODES.lastIndex,
                    onClick = {
                        if (!isSelected) {
                            languageHelper.saveLanguage(languageCode)
                            selectedLanguage = languageCode
                            onLanguageChanged()
                        }
                    }
                )
            }
        }
    }
}
