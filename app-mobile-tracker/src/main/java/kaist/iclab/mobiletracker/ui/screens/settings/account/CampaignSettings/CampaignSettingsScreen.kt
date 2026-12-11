package kaist.iclab.mobiletracker.ui.screens.settings.account.CampaignSettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.AppHeader
import kaist.iclab.mobiletracker.ui.components.DesignTokens
import kaist.iclab.mobiletracker.ui.components.MenuCard
import kaist.iclab.mobiletracker.ui.components.RowDivider
import kaist.iclab.mobiletracker.ui.components.SectionTitle
import kaist.iclab.mobiletracker.ui.theme.AppColors
import kaist.iclab.mobiletracker.viewmodels.settings.AccountSettingsViewModel
import org.koin.androidx.compose.koinViewModel

/**
 * Campaign details screen (no Figma frame): the joined campaign and the sensors it collects,
 * styled like the other settings sub-screens (header, section titles, white cards).
 */
@Composable
fun CampaignSettingsScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    viewModel: AccountSettingsViewModel = koinViewModel()
) {
    val selectedCampaignName by viewModel.selectedCampaignName.collectAsState()
    val activeSensors by viewModel.activeSensors.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        AppHeader(
            title = stringResource(R.string.menu_campaign),
            onBack = { navController.popBackStack() }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = DesignTokens.ScreenPadding,
                end = DesignTokens.ScreenPadding,
                bottom = DesignTokens.ScreenPadding
            ),
            verticalArrangement = Arrangement.Top
        ) {
            item {
                SectionTitle(text = stringResource(R.string.campaign_settings_current_title))
                MenuCard {
                    CardText(
                        text = selectedCampaignName
                            ?: stringResource(R.string.campaign_no_campaign_joined),
                        color = if (selectedCampaignName != null) AppColors.TextPrimary else AppColors.TextSecondary
                    )
                }
            }

            item {
                SectionTitle(
                    text = stringResource(R.string.campaign_settings_active_sensors_title),
                    modifier = Modifier.padding(top = DesignTokens.CardSpacing)
                )
            }

            if (activeSensors.isEmpty()) {
                item {
                    MenuCard {
                        CardText(
                            text = stringResource(R.string.campaign_settings_no_active_sensors),
                            color = AppColors.TextSecondary
                        )
                    }
                }
            } else {
                // One white card split across lazy items: round only the outer corners.
                itemsIndexed(activeSensors, key = { _, sensor -> sensor.id ?: sensor.name }) { index, sensor ->
                    val isFirst = index == 0
                    val isLast = index == activeSensors.lastIndex
                    val shape = RoundedCornerShape(
                        topStart = if (isFirst) 12.dp else 0.dp,
                        topEnd = if (isFirst) 12.dp else 0.dp,
                        bottomStart = if (isLast) 12.dp else 0.dp,
                        bottomEnd = if (isLast) 12.dp else 0.dp
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(AppColors.White)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                text = sensor.displayName,
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                                color = AppColors.TextPrimary
                            )
                            if (!sensor.description.isNullOrBlank()) {
                                Text(
                                    text = sensor.description,
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp,
                                    color = AppColors.TextSecondary,
                                    modifier = Modifier.padding(top = 3.dp)
                                )
                            }
                        }
                        if (!isLast) RowDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun CardText(text: String, color: Color) {
    Text(
        text = text,
        fontSize = 15.sp,
        lineHeight = 24.sp,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    )
}
