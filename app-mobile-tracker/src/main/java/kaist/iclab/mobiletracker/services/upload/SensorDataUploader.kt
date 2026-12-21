package kaist.iclab.mobiletracker.services.upload

import android.util.Log
import io.github.jan.supabase.auth.auth
import kaist.iclab.mobiletracker.Constants
import kaist.iclab.mobiletracker.helpers.SupabaseHelper
import kaist.iclab.mobiletracker.repository.AppError
import kaist.iclab.mobiletracker.repository.CampaignSensorRepository
import kaist.iclab.mobiletracker.repository.Result
import kaist.iclab.mobiletracker.repository.SensorUploadOutcome
import kaist.iclab.mobiletracker.services.SyncTimestampService
import kaist.iclab.mobiletracker.services.upload.cold.ColdStorageUploader
import kaist.iclab.mobiletracker.services.upload.handlers.SensorUploadHandler
import kaist.iclab.mobiletracker.services.upload.handlers.SensorUploadHandlerRegistry
import kaist.iclab.mobiletracker.utils.SupabaseSessionHelper
import kaist.iclab.mobiletracker.utils.toCampaignSensorName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

class SensorDataUploader(
    private val handlerRegistry: SensorUploadHandlerRegistry,
    private val supabaseHelper: SupabaseHelper,
    private val syncTimestampService: SyncTimestampService,
    private val campaignSensorRepository: CampaignSensorRepository,
    private val coldStorageUploader: ColdStorageUploader
) {
    companion object {
        private const val TAG = "SensorDataUploader"
    }

    private val uploadLocks = PerKeyLock()
    private val coldLocks = PerKeyLock()

    /**
     * Whether [sensorId] should upload: it's part of the currently joined campaign's active sensor
     * set, or it isn't campaign-gated at all (see [SensorUploadHandler.isCampaignGated]).
     */
    fun isSensorActive(sensorId: String): Boolean {
        if (handlerRegistry.getHandler(sensorId)?.isCampaignGated == false) return true
        val activeSensors = campaignSensorRepository.getActiveSensors().map { it.name }
        val campaignSensorName = sensorId.toCampaignSensorName()
        return activeSensors.contains(campaignSensorName)
    }

    /**
     * Batches [uploadSensorData] would send for [sensorId] right now — used to size the upload
     * progress bar. 0 for sensors outside the campaign, unknown to the registry, or up to date.
     */
    suspend fun pendingBatchCount(sensorId: String): Int {
        if (!isSensorActive(sensorId)) return 0
        val handler = handlerRegistry.getHandler(sensorId) ?: return 0
        return handler.pendingBatchCount(syncTimestampService.getUploadCursor(sensorId))
    }

    /**
     * @param onBatchUploaded Invoked after each batch Supabase accepts, so callers can advance a
     * progress bar in batch-sized steps instead of jumping once per sensor.
     */
    suspend fun uploadSensorData(
        sensorId: String,
        onBatchUploaded: suspend () -> Unit = {}
    ): SensorUploadOutcome =
        // A full sync and a manual upload can target one sensor at once. Taking turns stops them
        // sending the same rows and overwriting each other's upload position.
        uploadLocks.withLock(sensorId) { uploadWithLockHeld(sensorId, onBatchUploaded) }

    /** Whether [sensorId] is written to cold storage at all (survey responses and webapp logs aren't). */
    fun supportsColdStorage(sensorId: String): Boolean = coldStorageUploader.supports(sensorId)

    /** Whether [sensorId] has rows not yet in cold storage. */
    fun hasColdDataToUpload(sensorId: String): Boolean =
        isSensorActive(sensorId) && coldStorageUploader.hasPendingRows(sensorId)

    /** Files [uploadColdStorage] is expected to write for [sensorId], to size the progress bar. */
    fun pendingColdFileCount(sensorId: String): Int =
        if (isSensorActive(sensorId)) coldStorageUploader.pendingFileCount(sensorId) else 0

    /**
     * Writes [sensorId]'s pending rows to cold storage (see [ColdStorageUploader]). Independent of
     * [uploadSensorData]: its own cursor and its own lock, so the two can run side by side.
     *
     * @param flushPartial Also upload the last, not-yet-full chunk regardless of its age — true for
     * a manual upload, where the expectation is that everything on the phone gets uploaded.
     * @param onFileUploaded Invoked after each file lands, to advance a progress bar.
     */
    suspend fun uploadColdStorage(
        sensorId: String,
        flushPartial: Boolean,
        onFileUploaded: suspend () -> Unit = {}
    ): SensorUploadOutcome = coldLocks.withLock(sensorId) {
        if (!coldStorageUploader.supports(sensorId)) return@withLock SensorUploadOutcome.UP_TO_DATE
        val initialized =
            withTimeoutOrNull(Constants.Network.AUTH_AWAIT_INITIALIZATION_TIMEOUT_MS.milliseconds) {
                supabaseHelper.supabaseClient.auth.awaitInitialization()
            } != null
        if (!initialized) {
            return@withLock SensorUploadOutcome(
                0, 0, isUpToDate = false, error = IllegalStateException("Auth session not ready")
            )
        }
        val userUuid = getUserUuid() ?: return@withLock SensorUploadOutcome(
            0, 0, isUpToDate = false, error = IllegalStateException("User not logged in")
        )
        try {
            val outcome = coldStorageUploader.upload(sensorId, userUuid, flushPartial, onFileUploaded)
            outcome.error?.let { Log.w(TAG, "Cold storage upload failed for $sensorId", it) }
            SensorUploadOutcome(
                succeededCount = outcome.rows,
                attemptedCount = outcome.attemptedRows,
                isUpToDate = outcome.attemptedRows == 0 && outcome.error == null,
                error = outcome.error
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Cold storage upload crashed for $sensorId: ${e.message}", e)
            SensorUploadOutcome(0, 0, isUpToDate = false, error = e)
        }
    }

    private suspend fun uploadWithLockHeld(
        sensorId: String,
        onBatchUploaded: suspend () -> Unit
    ): SensorUploadOutcome {
        val handler = handlerRegistry.getHandler(sensorId)
        if (handler == null) {
            Log.w(TAG, "No upload handler found for sensor: $sensorId")
            return SensorUploadOutcome(
                0, 0, isUpToDate = false,
                error = UnsupportedOperationException("Upload not implemented for sensor: $sensorId")
            )
        }

        val lastUploadCursor = syncTimestampService.getUploadCursor(sensorId)
        // The denominator of the success rate, measured before a single row is sent: everything
        // sitting in local storage that this run set out to upload. It cannot be derived after the
        // fact from how far the cursor moved — a run cut short by the network leaves the cursor
        // exactly where the last accepted batch put it, so "records the cursor passed" counts only
        // the successes and every interrupted upload would report a perfect 100%.
        val pendingBefore = handler.pendingRecordCount(lastUploadCursor)
        // The upload this one waited for may have sent everything already.
        if (pendingBefore == 0) return SensorUploadOutcome.UP_TO_DATE

        // Belt-and-suspenders: normally SupabaseHelper's enableLifecycleCallbacks = false keeps
        // SessionStatus from ever getting stuck at Initializing mid-upload. If it does anyway (any
        // other cause), don't let this sensor's upload wedge every sensor queued after it — fail
        // this one cleanly and let the caller move on, same as a real timed-out network call would.
        val initialized =
            withTimeoutOrNull(Constants.Network.AUTH_AWAIT_INITIALIZATION_TIMEOUT_MS.milliseconds) {
                supabaseHelper.supabaseClient.auth.awaitInitialization()
            } != null
        if (!initialized) {
            Log.e(TAG, "Timed out waiting for Supabase auth to initialize; skipping $sensorId")
            return SensorUploadOutcome(
                0,
                0,
                isUpToDate = false,
                error = IllegalStateException("Auth session not ready")
            )
        }

        val userUuid = getUserUuid()
        if (userUuid == null) {
            Log.e(TAG, "Cannot upload data: No user UUID available")
            return SensorUploadOutcome(
                0,
                0,
                isUpToDate = false,
                error = IllegalStateException("User not logged in")
            )
        }

        // Only start skipping a whole "poison" batch once the exact same spot has already failed
        // this way repeatedly across separate upload cycles (see
        // SyncTimestampService.recordUploadFailureAtCursor) — a single rejection is treated
        // normally first, in case it's transient-looking rather than a genuinely bad batch.
        val allowQuarantine = syncTimestampService.getUploadFailureStreak(sensorId) >=
                Constants.Network.QUARANTINE_AFTER_FAILED_UPLOAD_CYCLES

        // Counted per batch from what the handler actually sent, rather than inferred from the
        // cursor delta: the cursor is a row id, and deleted rows (deleteRecord / pruneData) leave
        // gaps in it, which would inflate the count.
        var succeededRecords = 0
        var quarantinedRecords = 0

        return try {
            // Persist the cursor as each batch lands rather than only once the sensor finishes, so
            // an error part-way through a large backlog keeps the batches that already reached
            // Supabase instead of re-uploading them on every retry.
            val result = handler.uploadData(
                userUuid,
                lastUploadCursor,
                allowQuarantine = allowQuarantine,
                onBatchUploaded = { cursor, recordCount ->
                    syncTimestampService.setUploadCursor(sensorId, cursor)
                    syncTimestampService.addUploadStats(sensorId, succeededBatches = 1)
                    succeededRecords += recordCount
                    onBatchUploaded()
                },
                onBatchQuarantined = { cursor, recordCount, reason ->
                    syncTimestampService.setUploadCursor(sensorId, cursor)
                    syncTimestampService.addUploadStats(
                        sensorId,
                        quarantinedRecordCount = recordCount
                    )
                    quarantinedRecords += recordCount
                    Log.w(
                        TAG,
                        "Gave up on $recordCount $sensorId record(s) up to cursor $cursor: $reason"
                    )
                    onBatchUploaded()
                }
            )

            val cursorAfter = syncTimestampService.getUploadCursor(sensorId)
            val succeeded = succeededRecords
            // What this run took on. Normally that's the backlog measured up front, but sensors keep
            // collecting while the upload runs and each pass drains until the store is empty, so a
            // long run can legitimately get through more than it started with — hence the max,
            // which also keeps the rate from ever exceeding 100%.
            val attempted = maxOf(pendingBefore, succeeded + quarantinedRecords)

            when (result) {
                is Result.Success -> {
                    syncTimestampService.updateLastSuccessfulUpload(sensorId)
                    syncTimestampService.clearUploadFailureStreak(sensorId)

                    SensorUploadOutcome(succeeded, attempted, isUpToDate = false)
                }

                is Result.Error -> {
                    // Only a decisive server rejection counts toward the quarantine streak — a
                    // network/timeout/auth-not-ready failure says nothing about whether this data
                    // is actually the problem, so it must not push a sensor closer to giving up on
                    // real data over what might just be the network being briefly unavailable.
                    if (result.exception is AppError.ServerRejected) {
                        // onBatchUploaded already persisted the cursor for whatever got through
                        // before the failing batch, so this read reflects exactly where it's stuck.
                        val streak =
                            syncTimestampService.recordUploadFailureAtCursor(sensorId, cursorAfter)
                        Log.w(
                            TAG,
                            "$sensorId upload rejected by server (cycle $streak/" +
                                    "${Constants.Network.QUARANTINE_AFTER_FAILED_UPLOAD_CYCLES} at this spot)"
                        )
                    }
                    SensorUploadOutcome(
                        succeeded,
                        attempted,
                        isUpToDate = false,
                        error = result.exception
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Error uploading sensor data for $sensorId: ${e.message}", e)
            // Same accounting as the Result.Error path above — batches that landed before this
            // threw still count, so the summary reports how far it got rather than a flat zero.
            SensorUploadOutcome(
                succeededRecords,
                maxOf(pendingBefore, succeededRecords + quarantinedRecords),
                isUpToDate = false,
                error = e
            )
        }
    }

    suspend fun hasDataToUpload(sensorId: String): Boolean {
        if (!isSensorActive(sensorId)) {
            return false
        }
        return try {
            val handler = handlerRegistry.getHandler(sensorId) ?: return false
            val lastUploadCursor = syncTimestampService.getUploadCursor(sensorId)
            handler.hasDataToUpload(lastUploadCursor)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Error checking data availability for sensor $sensorId: ${e.message}", e)
            false
        }
    }

    private fun getUserUuid(): String? {
        var userUuid = SupabaseSessionHelper.getUuidOrNull(supabaseHelper.supabaseClient)
        if (userUuid.isNullOrEmpty()) {
            userUuid = syncTimestampService.getCachedUserUuid()
        }
        return userUuid?.takeIf { it.isNotEmpty() }
    }
}
