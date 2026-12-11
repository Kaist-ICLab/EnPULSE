package kaist.iclab.mobiletracker.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.navigation.Screen
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.AppMenuItem
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.theme.AppColors

/**
 * Settings tab (Figma "설정"): three menu cards that open the settings sub-screens.
 */
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    navController: NavController
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(title = stringResource(R.string.nav_settings))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = DesignTokens.ScreenPadding,
                    end = DesignTokens.ScreenPadding,
                    bottom = DesignTokens.ScreenPadding
                ),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.CardSpacing)
        ) {
            MenuCard {
                AppMenuItem(
                    title = stringResource(R.string.menu_account),
                    icon = Icons.Filled.AccountBox,
                    onClick = { navController.navigate(Screen.Account.route) },
                    iconTint = AppColors.IconAccount
                )
                AppMenuItem(
                    title = stringResource(R.string.menu_server_sync),
                    icon = Icons.Filled.CloudSync,
                    onClick = { navController.navigate(Screen.ServerSync.route) },
                    iconTint = AppColors.IconSync
                )
                AppMenuItem(
                    title = stringResource(R.string.menu_server_connection),
                    icon = Icons.Filled.Storage,
                    onClick = { navController.navigate(Screen.ServerConnection.route) },
                    showDivider = false,
                    iconTint = AppColors.IconSync
                )
            }

            MenuCard {
                AppMenuItem(
                    title = stringResource(R.string.menu_phone_sensor),
                    icon = Icons.Filled.PhoneAndroid,
                    onClick = { navController.navigate(Screen.PhoneSensor.route) },
                    iconTint = AppColors.IconPhone
                )
                AppMenuItem(
                    title = stringResource(R.string.menu_permission),
                    icon = Icons.Filled.Security,
                    onClick = { navController.navigate(Screen.Permission.route) },
                    showDivider = false,
                    iconTint = AppColors.IconSecurity
                )
            }

            MenuCard {
                AppMenuItem(
                    title = stringResource(R.string.menu_language),
                    icon = Icons.Filled.Language,
                    onClick = { navController.navigate(Screen.Language.route) },
                    iconTint = AppColors.IconLanguage
                )
                AppMenuItem(
                    title = stringResource(R.string.menu_about),
                    icon = Icons.Filled.Info,
                    onClick = { navController.navigate(Screen.About.route) },
                    showDivider = false,
                    iconTint = AppColors.IconInfo
                )
            }
        }
    }
}
