package kaist.iclab.mobiletracker.ui.screens.settings.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.helpers.ImageAsset
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.theme.AppColors

private const val LAB_WEBSITE_URL = "https://ic.kaist.ac.kr/"

/**
 * About screen (Figma "정보"): logo, app name, description, version and the lab credit with a
 * link to its website.
 */
@Composable
fun AboutSettingsScreen(
    modifier: Modifier = Modifier,
    navController: NavController
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    val appVersion = remember {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "Unknown"
        } catch (_: Exception) {
            "Unknown"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(
            title = stringResource(R.string.menu_about),
            onBack = { navController.popBackStack() }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ImageAsset(
                assetPath = "icon.png",
                contentDescription = stringResource(R.string.mobile_tracker_logo),
                modifier = Modifier.size(60.dp)
            )
            Spacer(Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.app_name),
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 32.sp,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.about_description),
                fontSize = 14.sp,
                lineHeight = 24.sp,
                color = AppColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .widthIn(max = 306.dp)
                    .padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(32.dp))

            // 292dp-wide row on a 360dp screen: 34dp side margins.
            InfoRow(
                label = stringResource(R.string.version_label),
                value = appVersion,
                modifier = Modifier.padding(horizontal = 34.dp)
            )
            Spacer(Modifier.height(32.dp))

            Text(
                text = stringResource(R.string.about_developed_by),
                fontSize = 14.sp,
                lineHeight = 24.sp,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            TextButton(
                onClick = { uriHandler.openUri(LAB_WEBSITE_URL) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.about_visit_website),
                    color = AppColors.PrimaryColor,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

/** Figma "Info Row": 14sp gray label and 14sp value at either end, 12dp vertical padding. */
@Composable
private fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            lineHeight = 24.sp,
            color = AppColors.TextSecondary
        )
        Text(
            text = value,
            fontSize = 14.sp,
            lineHeight = 24.sp,
            color = AppColors.TextPrimary
        )
    }
}
