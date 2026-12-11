package kaist.iclab.mobiletracker.viewmodels.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kaist.iclab.mobiletracker.data.campaign.CampaignData
import kaist.iclab.mobiletracker.repository.CampaignRepository
import kaist.iclab.mobiletracker.repository.HomeRepository
import kaist.iclab.mobiletracker.repository.UserProfileRepository
import kaist.iclab.mobiletracker.repository.WatchConnectionStatus
import kaist.iclab.tracker.sensor.controller.BackgroundController
import kaist.iclab.tracker.sensor.controller.ControllerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.time.Duration.Companion.minutes

/**
 * UI state for the Home screen.
 *
 * @property isTrackingActive Whether sensor data collection is currently active
 * @property userName Display name of the logged-in user
 * @property campaignName Name of the user's campaign, null while unknown
 * @property campaignDescription Description of the user's campaign, if any
 * @property campaignStartDate First day of the campaign period, if known
 * @property campaignEndDate Last day of the campaign period, if known
 * @property campaignProgress Elapsed fraction (0..1) of the campaign period, null without dates
 * @property watchStatus Connection status of the paired smartwatch
 * @property connectedDevices List of currently connected device names
 */
data class HomeUiState(
    val isTrackingActive: Boolean = false,
    val userName: String? = null,
    val campaignName: String? = null,
    val campaignDescription: String? = null,
    val campaignStartDate: LocalDate? = null,
    val campaignEndDate: LocalDate? = null,
    val campaignProgress: Float? = null,
    val watchStatus: WatchConnectionStatus = WatchConnectionStatus.DISCONNECTED,
    val connectedDevices: List<String> = emptyList()
)

/**
 * ViewModel for the Home screen.
 *
 * Combines the background controller state (tracking on/off), the user profile, the user's
 * campaign and the watch connection info into [HomeUiState].
 *
 * Starting/stopping collection is done through [kaist.iclab.mobiletracker.viewmodels.settings.SettingsViewModel],
 * which owns the start/stop flow (notification permission, auto-sync, timestamps).
 */
class HomeViewModel(
    homeRepository: HomeRepository,
    backgroundController: BackgroundController,
    userProfileRepository: UserProfileRepository,
    private val campaignRepository: CampaignRepository,
) : ViewModel() {

    // Note: Full study configuration sync (profile, sensors, surveys) is handled by AuthViewModel
    // at startup/login and by AccountSettingsViewModel for manual reloads.
    // HomeViewModel purely observes the resulting states.

    // Today's date, re-checked every minute so the campaign progress follows midnight.
    private val todayFlow = flow {
        while (true) {
            emit(LocalDate.now())
            delay(1.minutes)
        }
    }.distinctUntilChanged()

    init {
        // Campaign details are only cached in memory; load them when the user's campaign is
        // missing from the cache. The repository refuses while collection is running, in which
        // case the card falls back to a generic title.
        viewModelScope.launch {
            userProfileRepository.profileFlow
                .map { it?.campaignId }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { campaignId ->
                    if (campaignRepository.campaignsFlow.value.none { it.id == campaignId }) {
                        campaignRepository.fetchCampaigns()
                    }
                }
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        backgroundController.controllerStateFlow,
        userProfileRepository.profileFlow,
        campaignRepository.campaignsFlow,
        todayFlow,
        homeRepository.getWatchConnectionInfo()
    ) { state, profile, campaigns, today, watchInfo ->
        val campaign: CampaignData? = profile?.campaignId?.let { id -> campaigns.find { it.id == id } }
        val startDate = parseCampaignDate(campaign?.start_date)
        val endDate = parseCampaignDate(campaign?.end_date)
        HomeUiState(
            isTrackingActive = state.flag == ControllerState.FLAG.RUNNING,
            userName = profile?.email?.split("@")?.firstOrNull()
                ?.replaceFirstChar { it.uppercase() } ?: "User",
            campaignName = campaign?.name,
            campaignDescription = campaign?.description?.takeIf { it.isNotBlank() },
            campaignStartDate = startDate,
            campaignEndDate = endDate,
            campaignProgress = campaignProgress(startDate, endDate, today),
            watchStatus = watchInfo.status,
            connectedDevices = watchInfo.connectedDevices
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState()
    )
}

/**
 * Parses a campaign date sent by the server, either an ISO date ("2026-11-11") or an ISO
 * timestamp ("2026-11-11T09:00:00+09:00"; only the date part is used). Null if absent or invalid.
 */
internal fun parseCampaignDate(value: String?): LocalDate? {
    if (value.isNullOrBlank() || value.length < 10) return null
    return try {
        LocalDate.parse(value.substring(0, 10))
    } catch (_: DateTimeParseException) {
        null
    }
}

/**
 * Elapsed fraction of the campaign period [start]..[end] on [today], clamped to 0..1.
 * Null when either date is unknown.
 */
internal fun campaignProgress(start: LocalDate?, end: LocalDate?, today: LocalDate): Float? {
    if (start == null || end == null) return null
    val total = ChronoUnit.DAYS.between(start, end)
    if (total <= 0) return if (today.isBefore(start)) 0f else 1f
    val elapsed = ChronoUnit.DAYS.between(start, today)
    return (elapsed.toFloat() / total).coerceIn(0f, 1f)
}
