package kaist.iclab.mobiletracker.viewmodels.onboarding

import android.Manifest
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kaist.iclab.mobiletracker.data.campaign.CampaignData
import kaist.iclab.mobiletracker.repository.AppError
import kaist.iclab.mobiletracker.repository.CampaignRepository
import kaist.iclab.mobiletracker.repository.CampaignSensorRepository
import kaist.iclab.mobiletracker.repository.Result
import kaist.iclab.mobiletracker.repository.UserProfileRepository
import kaist.iclab.mobiletracker.repository.onFailure
import kaist.iclab.mobiletracker.repository.onSuccess
import kaist.iclab.mobiletracker.utils.toCampaignSensorName
import kaist.iclab.tracker.permission.AndroidPermissionManager
import kaist.iclab.tracker.permission.Permission
import kaist.iclab.tracker.permission.PermissionState
import kaist.iclab.tracker.permission.getPermissionState
import kaist.iclab.tracker.sensor.controller.BackgroundController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The screens of the onboarding flow, in order. */
enum class OnboardingStep {
    /** Pick a campaign from the server's list. */
    CAMPAIGN_LIST,

    /** "Join <campaign>?" with the campaign's description. */
    CONFIRM,

    /** One permission per screen, see [OnboardingUiState.permissionSteps]. */
    PERMISSION,

    /** The permissions that were still not granted after the permission steps. */
    DENIED_SUMMARY,

    /** Phone-to-server auto sync interval and network. */
    SYNC
}

/**
 * A permission asked for during onboarding.
 *
 * @property sensorIds ids of the campaign's sensors that need it; empty for app-wide permissions
 *                     (notifications, battery optimization).
 */
data class OnboardingPermission(
    val permission: Permission,
    val sensorIds: List<String>
)

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.CAMPAIGN_LIST,
    val campaigns: List<CampaignData> = emptyList(),
    val selectedCampaign: CampaignData? = null,
    val permissionSteps: List<OnboardingPermission> = emptyList(),
    val permissionIndex: Int = 0,
    val isLoading: Boolean = false,
    val error: String? = null,
    val isComplete: Boolean = false
)

/**
 * Drives onboarding: pick and join a campaign, then go through the permissions the campaign's
 * sensors need, then set up auto sync.
 *
 * Joining publishes the profile's campaign, but navigation to Home waits for [finish] so the
 * permission and sync steps are shown first.
 */
class OnboardingViewModel(
    private val campaignRepository: CampaignRepository,
    private val userProfileRepository: UserProfileRepository,
    private val campaignSensorRepository: CampaignSensorRepository,
    private val backgroundController: BackgroundController,
    private val permissionManager: AndroidPermissionManager
) : ViewModel() {

    companion object {
        /**
         * Bluetooth scanning permissions (Android's "Nearby devices" group). The settings screen
         * does not list them, so onboarding asks for them itself when a campaign sensor needs them.
         */
        val NearbyDevicesPermission: Permission? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Permission(
                    name = "Nearby Devices",
                    ids = arrayOf(
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT
                    )
                )
            } else {
                null
            }

        /** Needed by the app itself rather than by a sensor, so asked for regardless of the campaign. */
        private val appWidePermissionIds = setOf(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
        )
    }

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    /** Permissions this app declares, in the settings screen's order plus [NearbyDevicesPermission]. */
    private val candidatePermissions: List<Permission> =
        (Permission.supportedPermissions.toList() + listOfNotNull(NearbyDevicesPermission))
            .filter { p -> p.ids.all(permissionManager::isDeclared) }

    /** Live state of every id in [candidatePermissions]. */
    val permissionStates: StateFlow<Map<String, PermissionState>> =
        permissionManager.getPermissionFlow(
            candidatePermissions.flatMap { it.ids.toList() }.distinct().toTypedArray()
        )

    /** Set when a request leaves the app (system dialog or settings page); cleared on return. */
    private var awaitingRequestResult = false

    init {
        loadCampaigns()
    }

    private fun loadCampaigns() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            campaignRepository.fetchCampaigns()
                .onSuccess { campaigns ->
                    _uiState.update { state ->
                        // With a single campaign there is nothing to pick: go straight to confirming it.
                        val only = campaigns.singleOrNull()
                        if (only != null && state.step == OnboardingStep.CAMPAIGN_LIST) {
                            state.copy(
                                campaigns = campaigns,
                                isLoading = false,
                                selectedCampaign = only,
                                step = OnboardingStep.CONFIRM
                            )
                        } else {
                            state.copy(campaigns = campaigns, isLoading = false)
                        }
                    }
                }
                .onFailure { error ->
                    // Keys, not raw messages: a Supabase exception message carries the request URL
                    // and headers, which is unreadable and should not be shown to users.
                    val errorKey = when (error) {
                        is AppError.CollectionRunning -> "turn_off_data_collection_first"
                        is AppError.Network, is AppError.Timeout -> "error_server_unreachable"
                        else -> "error_generic"
                    }
                    _uiState.update { it.copy(isLoading = false, error = errorKey) }
                }
        }
    }

    fun selectCampaign(campaign: CampaignData) {
        _uiState.update {
            it.copy(selectedCampaign = campaign, step = OnboardingStep.CONFIRM, error = null)
        }
    }

    suspend fun joinCampaign(password: String): Result<Boolean> {
        val selectedCampaign = _uiState.value.selectedCampaign
            ?: return Result.Error(AppError.Validation("No campaign selected"))
        return campaignRepository.joinCampaign(selectedCampaign.idString, password)
    }

    /** After [joinCampaign] succeeded: load the campaign's config, then go on to permissions. */
    fun onJoined() {
        _uiState.value.selectedCampaign ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            // Membership is already registered server-side by the join-campaign
            // edge function; just sync profile, sensors, and surveys.
            when (val result = userProfileRepository.syncFullStudyConfig()) {
                is Result.Success -> {
                    val steps = buildPermissionSteps()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            permissionSteps = steps,
                            permissionIndex = 0,
                            step = if (steps.isEmpty()) OnboardingStep.SYNC else OnboardingStep.PERMISSION
                        )
                    }
                }

                is Result.Error -> {
                    _uiState.update { it.copy(isLoading = false, error = result.message) }
                }
            }
        }
    }

    /**
     * The permissions to ask for, in the settings screen's order: those not granted yet that the
     * app needs itself or that one of the campaign's sensors needs. A permission matches a sensor
     * through its first id (e.g. "Background Location" through ACCESS_BACKGROUND_LOCATION).
     */
    private fun buildPermissionSteps(): List<OnboardingPermission> {
        val activeNames = campaignSensorRepository.getActiveSensors().map { it.name }.toSet()
        val activeSensors = backgroundController.sensors
            .filter { it.id.toCampaignSensorName() in activeNames }
        val states = permissionStates.value

        return candidatePermissions.mapNotNull { permission ->
            val state = permission.getPermissionState(states)
            if (state == PermissionState.GRANTED || state == PermissionState.UNSUPPORTED) {
                return@mapNotNull null
            }
            val primaryId = permission.ids.first()
            val sensorIds = activeSensors.filter { primaryId in it.permissions }.map { it.id }
            if (sensorIds.isEmpty() && primaryId !in appWidePermissionIds) {
                null
            } else {
                OnboardingPermission(permission, sensorIds)
            }
        }
    }

    /**
     * Asks for [permission]: the system dialog, or its settings page when the dialog can no longer
     * be shown. The flow moves on once the user comes back, see [onReturnedToApp].
     */
    fun requestPermission(permission: Permission) {
        awaitingRequestResult = true
        if (permission.getPermissionState(permissionStates.value) == PermissionState.PERMANENTLY_DENIED) {
            permissionManager.openPermissionSettings(permission.ids.first())
        } else {
            permissionManager.request(permission.ids)
        }
    }

    /**
     * Called when the app is back in front after leaving it, or when the current step's permission
     * became granted. Advances past the current permission step if it was waiting on a request.
     */
    fun onReturnedToApp() {
        if (!awaitingRequestResult) return
        awaitingRequestResult = false
        if (_uiState.value.step == OnboardingStep.PERMISSION) nextPermission()
    }

    /**
     * Goes to the next permission step that is still not granted (one request can grant several,
     * e.g. background location also grants location), or past the last one.
     */
    fun nextPermission() {
        awaitingRequestResult = false
        val state = _uiState.value
        val states = permissionStates.value
        val next = (state.permissionIndex + 1..state.permissionSteps.lastIndex).firstOrNull { index ->
            state.permissionSteps[index].permission.getPermissionState(states) != PermissionState.GRANTED
        }
        if (next != null) {
            _uiState.update { it.copy(permissionIndex = next) }
        } else {
            _uiState.update {
                it.copy(step = if (hasDenied()) OnboardingStep.DENIED_SUMMARY else OnboardingStep.SYNC)
            }
        }
    }

    /** The asked-for permissions that are still not granted, for the summary step. */
    fun deniedPermissions(states: Map<String, PermissionState>): List<Permission> =
        _uiState.value.permissionSteps.map { it.permission }.filter {
            it.getPermissionState(states) != PermissionState.GRANTED
        }

    private fun hasDenied(): Boolean = deniedPermissions(permissionStates.value).isNotEmpty()

    fun confirmDenied() {
        _uiState.update { it.copy(step = OnboardingStep.SYNC) }
    }

    fun finish() {
        _uiState.update { it.copy(isComplete = true) }
    }

    /** Whether [back] has a previous step to go to; otherwise the system handles back. */
    fun canGoBack(state: OnboardingUiState): Boolean = when (state.step) {
        OnboardingStep.CAMPAIGN_LIST -> false
        // Not while the joined campaign's config is loading.
        OnboardingStep.CONFIRM -> !state.isLoading
        // Joined already: the first permission step has no way back to the campaign choice.
        OnboardingStep.PERMISSION -> state.permissionIndex > 0
        OnboardingStep.DENIED_SUMMARY -> state.permissionSteps.isNotEmpty()
        OnboardingStep.SYNC -> state.permissionSteps.isNotEmpty()
    }

    fun back() {
        awaitingRequestResult = false
        val state = _uiState.value
        when (state.step) {
            OnboardingStep.CAMPAIGN_LIST -> Unit
            OnboardingStep.CONFIRM -> cancelConfirm()
            OnboardingStep.PERMISSION -> if (state.permissionIndex > 0) {
                _uiState.update { it.copy(permissionIndex = it.permissionIndex - 1) }
            }
            OnboardingStep.DENIED_SUMMARY -> _uiState.update {
                it.copy(step = OnboardingStep.PERMISSION, permissionIndex = it.permissionSteps.lastIndex)
            }
            OnboardingStep.SYNC -> if (state.permissionSteps.isNotEmpty()) {
                if (hasDenied()) {
                    _uiState.update { it.copy(step = OnboardingStep.DENIED_SUMMARY) }
                } else {
                    _uiState.update {
                        it.copy(
                            step = OnboardingStep.PERMISSION,
                            permissionIndex = it.permissionSteps.lastIndex
                        )
                    }
                }
            }
        }
    }

    /** "Cancel" on the confirmation: back to the campaign list. */
    fun cancelConfirm() {
        _uiState.update {
            it.copy(step = OnboardingStep.CAMPAIGN_LIST, selectedCampaign = null, error = null)
        }
    }
}
