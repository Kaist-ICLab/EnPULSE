package kaist.iclab.mobiletracker.viewmodels.settings

import android.Manifest
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kaist.iclab.mobiletracker.repository.CampaignSensorRepository
import kaist.iclab.mobiletracker.services.AutoSyncManager
import kaist.iclab.mobiletracker.services.SyncTimestampService
import kaist.iclab.mobiletracker.utils.SensorTypeHelper
import kaist.iclab.mobiletracker.utils.toCampaignSensorName
import kaist.iclab.tracker.permission.AndroidPermissionManager
import kaist.iclab.tracker.permission.PermissionState
import kaist.iclab.tracker.sensor.controller.BackgroundController
import kaist.iclab.tracker.sensor.core.Sensor
import kaist.iclab.tracker.sensor.core.SensorState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Settings screen.
 *
 * Manages sensor toggle states, permission requests, and data collection lifecycle.
 * Observes background controller state changes and automatically starts/stops the
 * PhoneSensorDataService accordingly.
 *
 * Key responsibilities:
 * - Toggle individual sensors on/off
 * - Request and observe permissions
 * - Start/stop data logging
 * - Manage AutoSyncService lifecycle
 *
 * @param backgroundController Controller managing sensor background collection
 * @param permissionManager Manager for Android permission requests
 * @param syncTimestampService Service for tracking sync timestamps
 * @param campaignSensorRepository Repository for campaign-specific sensor configurations
// * @param bleHelper Helper for BLE communication
// * @param surveyService Service for fetching surveys from Supabase
// * @param campaignRepository Repository for campaign information
// * @param userProfileRepository Repository for user profile information (to get selected campaign)
// * @param microEmaConfigStorage Storage for MicroEMA sensor configuration
 * @param autoSyncManager Wrapper for starting/stopping the auto-sync service
 */
class SettingsViewModel(
    private val backgroundController: BackgroundController,
    private val permissionManager: AndroidPermissionManager,
    private val syncTimestampService: SyncTimestampService,
    private val campaignSensorRepository: CampaignSensorRepository,
    private val autoSyncManager: AutoSyncManager
) : ViewModel() {
    companion object {
        private const val TAG = "SettingsViewModel"
    }

    // One-shot UI events (e.g. toasts), collected by the host screen.
    private val _uiEvent = MutableSharedFlow<SettingsUiEvent>()
    val uiEvent: SharedFlow<SettingsUiEvent> = _uiEvent.asSharedFlow()


    private val sensors = backgroundController.sensors

    val sensorMap = sensors.associateBy { it.name }

    // Reactive filtered sensor state based on active campaign sensors
    val sensorState: StateFlow<Map<String, StateFlow<SensorState>>> =
        campaignSensorRepository.activeSensorsFlow
            .combine(MutableStateFlow(sensors)) { activeSensors, allSensors ->
                val activeNames = activeSensors.map { it.name }
                allSensors.filter { sensor: Sensor<*, *> ->
                    val campaignSensorName = sensor.id.toCampaignSensorName()
                    activeNames.contains(campaignSensorName)
                }.associate { sensor: Sensor<*, *> -> sensor.name to sensor.sensorStateFlow }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = sensors.associate { it.name to it.sensorStateFlow }
            )
    val controllerState = backgroundController.controllerStateFlow

    /**
     * Watch sensor IDs the joined campaign collects (the same list pushed to the watch over
     * BLE). The phone has no per-sensor on/off control for the watch, so this is read-only.
     */
    val activeWatchSensorIds: StateFlow<List<String>> =
        campaignSensorRepository.activeSensorsFlow
            .map { activeSensors ->
                val activeNames = activeSensors.map { it.name }.toSet()
                SensorTypeHelper.watchSensorIds.filter { it.toCampaignSensorName() in activeNames }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = SensorTypeHelper.activeWatchSensorIds(campaignSensorRepository).toList()
            )

    init {
        // Note: PhoneSensorDataService lifecycle is managed at the Application level
        // (MobileTrackerApplication) to survive ViewModel recreation.
    }


    /**
     * Toggles a sensor on or off based on its current state
     */
    fun toggleSensor(sensorName: String) {
        val sensor = getSensor(sensorName) ?: return
        val currentState = sensorState.value[sensorName]?.value?.flag ?: return

        when (currentState) {
            SensorState.FLAG.DISABLED -> enableSensor(sensor, sensorName)
            SensorState.FLAG.ENABLED -> disableSensor(sensor, sensorName)
            else -> Unit
        }
    }

    /**
     * Gets a sensor by name, logging an error if not found
     */
    private fun getSensor(sensorName: String): Sensor<*, *>? {
        return sensorMap[sensorName] ?: run {
            Log.e(TAG, "Sensor not found: $sensorName")
            null
        }
    }

    /**
     * Enables a sensor by checking permissions. If they are not granted, it prevents enabling.
     */
    private fun enableSensor(sensor: Sensor<*, *>, sensorName: String) {
        val permissionFlow = permissionManager.getPermissionFlow(sensor.permissions)
        val allGranted = permissionFlow.value.values.all { it == PermissionState.GRANTED }
        if (!allGranted) {
            // Automatically request the missing permissions
            permissionManager.request(sensor.permissions)

            // Wait for permissions to be granted, then enable the sensor
            observePermissionFlow(
                permissions = sensor.permissions,
                onGranted = {
                    try {
                        sensor.enable()
                    } catch (e: Exception) {
                        Log.e(TAG, "Error enabling sensor $sensorName: ${e.message}", e)
                    }
                },
                errorContext = sensorName
            )
            return
        }

        try {
            sensor.enable()
        } catch (e: Exception) {
            Log.e(TAG, "Error enabling sensor $sensorName: ${e.message}", e)
        }
    }

    /**
     * Disables a sensor
     */
    private fun disableSensor(sensor: Sensor<*, *>, sensorName: String) {
        try {
            sensor.disable()
        } catch (e: Exception) {
            Log.e(TAG, "Error disabling sensor $sensorName: ${e.message}", e)
        }
    }

    /**
     * Observes permission flow and executes callback when all permissions are granted
     */
    private fun observePermissionFlow(
        permissions: Array<String>,
        onGranted: () -> Unit,
        errorContext: String
    ) {
        var job: Job? = null
        job = viewModelScope.launch {
            try {
                permissionManager.getPermissionFlow(permissions)
                    .collect { permissionMap ->
                        if (permissionMap.values.all { it == PermissionState.GRANTED }) {
                            try {
                                onGranted()
                            } catch (e: Exception) {
                                Log.e(
                                    TAG,
                                    "Error in onGranted callback for $errorContext: ${e.message}",
                                    e
                                )
                            }
                            job?.cancel()
                        }
                    }
            } catch (e: Exception) {
                Log.e(TAG, "Error observing permission flow for $errorContext: ${e.message}", e)
                job?.cancel()
            }
        }
    }

    /**
     * Requests notification permission and automatically starts logging when granted.
     * For Android versions below 13, starts logging directly as permission is not required.
     */
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionManager.request(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            observeNotificationPermissionFlow()
        } else {
            // Android versions below 13 don't require notification permission
            startLoggingSafely()
        }
    }

    /**
     * Observes notification permission flow and starts logging when granted
     */
    private fun observeNotificationPermissionFlow() {
        observePermissionFlow(
            permissions = arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            onGranted = {
                startLoggingSafely()
            },
            errorContext = "notification permission"
        )
    }

    fun startLogging() {
        startLoggingSafely()
    }

    /**
     * Starts logging with error handling (internal safe method)
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun startLoggingSafely() {
        try {
            backgroundController.start()
            // Track when data collection starts
            syncTimestampService.updateDataCollectionStarted()
            // Start auto-sync service
            autoSyncManager.start()
        } catch (e: Exception) {
            Log.e(TAG, "Error starting logging: ${e.message}", e)
        }
    }

    /**
     * Stops logging with proper error handling
     */
    fun stopLogging() {
        try {
            backgroundController.stop()
            // Clear data collection started timestamp
            syncTimestampService.clearDataCollectionStarted()
            // Stop auto-sync service
            autoSyncManager.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping logging: ${e.message}", e)
        }
    }

}

/**
 * One-shot UI events emitted by [SettingsViewModel].
 */
sealed interface SettingsUiEvent {
    data class ShowToast(val messageResId: Int) : SettingsUiEvent
}

