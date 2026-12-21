package kaist.iclab.mobiletracker.services.upload.cold

import android.util.Log
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kaist.iclab.mobiletracker.Constants
import kaist.iclab.mobiletracker.db.obx.EncodedRow
import kaist.iclab.mobiletracker.db.obx.EpochMillisIsoSerializer
import kaist.iclab.mobiletracker.db.obx.SensorCsv
import kaist.iclab.mobiletracker.db.obx.SensorCsvReader
import kaist.iclab.mobiletracker.di.SensorDescriptor
import kaist.iclab.mobiletracker.helpers.SupabaseHelper
import kaist.iclab.mobiletracker.repository.ErrorClassifier
import kaist.iclab.mobiletracker.repository.Result
import kaist.iclab.mobiletracker.services.SyncTimestampService
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream
import kotlin.time.Duration.Companion.milliseconds

/**
 * Uploads each sensor's raw rows to cold storage: gzipped CSV files in the
 * [Constants.ColdStorage.BUCKET] Storage bucket, plus one row per file in the
 * [Constants.ColdStorage.MANIFEST_TABLE] table.
 *
 * Runs alongside the row-by-row Postgres upload with its own per-sensor cursor
 * ([SyncTimestampService.getColdCursor]), so either can fail or lag without affecting the other,
 * and the row upload can later be removed without touching this.
 *
 * One file per [SensorCsvReader] chunk: rows taken in ObjectBox id order — the same
 * insertion-order cursor the row upload uses, so BLE backfill with old timestamps is never skipped —
 * then sorted by timestamp within the file. Object path:
 *
 *   {uuid}/{table}/{yyyy-MM-dd of the file's first timestamp, UTC}/{segment}-{firstId}-{lastId}.csv.gz
 *
 * Retries are idempotent: the chosen id range and path are saved before uploading
 * ([SyncTimestampService.setColdPendingChunk]), the object is written with upsert and the manifest
 * row is upserted by path, so a retry overwrites instead of duplicating.
 *
 * Survey responses (insert-only tables) are not sensor streams and stay in Postgres only.
 */
class ColdStorageUploader(
    private val supabaseHelper: SupabaseHelper,
    private val syncTimestampService: SyncTimestampService,
    descriptors: List<SensorDescriptor<*>>,
    private val now: () -> Long = System::currentTimeMillis
) {
    private companion object {
        const val TAG = "ColdStorageUploader"
        const val FORMAT = "csv.gz/v1"
        val GZIP = ContentType("application", "gzip")
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)
    }

    /**
     * @param rows rows that landed in uploaded files
     * @param attemptedRows [rows] plus the rows of a file that failed; 0 when nothing was due
     */
    data class Outcome(
        val files: Int,
        val rows: Int,
        val attemptedRows: Int,
        val error: Throwable? = null
    )

    private class ColdSensor(val table: String, val reader: SensorCsvReader<*>)

    private val sensors: Map<String, ColdSensor> = descriptors
        .filter { it.insertOnlyColumns == null }
        .associate {
            it.sensorId to ColdSensor(
                it.supabaseTable,
                it.toCsvReader(SensorCsv.COLD_STORAGE_EXCLUDED_COLUMNS)
            )
        }

    fun supports(sensorId: String): Boolean = sensorId in sensors

    /** Whether [sensorId] has rows not yet in a cold file (including ones too recent to flush). */
    fun hasPendingRows(sensorId: String): Boolean {
        val sensor = sensors[sensorId] ?: return false
        return sensor.reader.store.hasDataWithIdAfter(syncTimestampService.getColdCursor(sensorId))
    }

    /** Rough number of files pending for [sensorId], for sizing a progress bar. */
    fun pendingFileCount(sensorId: String): Int {
        val sensor = sensors[sensorId] ?: return 0
        val pending = sensor.reader.store.countWithIdAfter(syncTimestampService.getColdCursor(sensorId))
        return ((pending + SensorCsvReader.CHUNK_MAX_ROWS - 1) / SensorCsvReader.CHUNK_MAX_ROWS).toInt()
    }

    /**
     * Uploads every complete chunk pending for [sensorId], then the final partial one if
     * [flushPartial] or its oldest row is older than [Constants.ColdStorage.PARTIAL_CHUNK_MIN_AGE_MS].
     * Callers must not run this concurrently for the same sensor (SensorDataUploader holds a
     * per-sensor lock around it).
     */
    suspend fun upload(
        sensorId: String,
        userUuid: String,
        flushPartial: Boolean = false,
        onFileUploaded: suspend () -> Unit = {}
    ): Outcome {
        val sensor = sensors[sensorId] ?: return Outcome(0, 0, 0)
        var files = 0
        var rows = 0
        while (true) {
            val chunk = nextChunk(sensorId, sensor, userUuid, flushPartial) ?: break
            when (val result = send(sensorId, sensor, userUuid, chunk)) {
                is Result.Success -> {
                    syncTimestampService.commitColdChunk(sensorId, chunk.endId)
                    files++
                    rows += chunk.rows.size
                    onFileUploaded()
                }

                is Result.Error -> {
                    Log.w(TAG, "$sensorId: cold upload of ${chunk.path} failed", result.exception)
                    return Outcome(files, rows, rows + chunk.rows.size, result.exception)
                }
            }
        }
        if (files > 0) Log.i(TAG, "$sensorId: uploaded $rows rows in $files file(s)")
        return Outcome(files, rows, rows)
    }

    // ---- chunk assembly ----------------------------------------------------------------------

    private class Chunk(val rows: List<EncodedRow>, val endId: Long, val path: String)

    private fun nextChunk(
        sensorId: String,
        sensor: ColdSensor,
        userUuid: String,
        flushPartial: Boolean
    ): Chunk? {
        val cursor = syncTimestampService.getColdCursor(sensorId)

        // Resume a chunk whose upload didn't complete: same id range, same path.
        syncTimestampService.getColdPendingChunk(sensorId)?.let { (endId, path) ->
            val rows = sensor.reader.read(cursor, endId, Int.MAX_VALUE, Int.MAX_VALUE)
            if (rows.isNotEmpty()) return Chunk(rows, endId, path)
            // Every row in it was deleted locally since; nothing left to send.
            syncTimestampService.commitColdChunk(sensorId, endId)
            return nextChunk(sensorId, sensor, userUuid, flushPartial)
        }

        val rows = sensor.reader.read(cursor)
        if (rows.isEmpty()) return null
        if (!flushPartial && !sensor.reader.isFull(rows) &&
            !sensor.reader.oldestIsOlderThan(cursor, Constants.ColdStorage.PARTIAL_CHUNK_MIN_AGE_MS, now())
        ) {
            return null
        }

        val endId = rows.last().id
        val minTimestamp = rows.minOf { it.timestamp }
        val segment = syncTimestampService.getColdSegment(sensorId)
        val path = "$userUuid/${sensor.table}/${DATE.format(Instant.ofEpochMilli(minTimestamp))}/" +
                "$segment-${cursor + 1}-$endId.csv.gz"
        syncTimestampService.setColdPendingChunk(sensorId, endId, path)
        return Chunk(rows, endId, path)
    }

    // ---- upload ------------------------------------------------------------------------------

    private suspend fun send(
        sensorId: String,
        sensor: ColdSensor,
        userUuid: String,
        chunk: Chunk
    ): Result<Unit> {
        val bytes = gzipCsv(sensor.reader, chunk.rows)
        val manifest = ColdStorageFileRow(
            path = chunk.path,
            uuid = userUuid,
            sensor = sensor.table,
            firstLocalId = chunk.rows.first().id,
            lastLocalId = chunk.endId,
            rowCount = chunk.rows.size,
            minTimestamp = chunk.rows.minOf { it.timestamp },
            maxTimestamp = chunk.rows.maxOf { it.timestamp },
            byteSize = bytes.size.toLong(),
            columns = sensor.reader.header,
            format = FORMAT
        )
        val timeout = Constants.Network.SUPABASE_REQUEST_TIMEOUT_MS.milliseconds
        val client = supabaseHelper.supabaseClient
        return ErrorClassifier.runClassified(sensorId, "cold upload ${chunk.path}") {
            withTimeout(timeout) {
                client.storage.from(Constants.ColdStorage.BUCKET).upload(chunk.path, bytes) {
                    upsert = true
                    contentType = GZIP
                }
            }
            withTimeout(timeout) {
                client.from(Constants.ColdStorage.MANIFEST_TABLE).upsert(manifest)
            }
            Unit
        }
    }

    private fun gzipCsv(reader: SensorCsvReader<*>, rows: List<EncodedRow>): ByteArray {
        val bytes = ByteArrayOutputStream(rows.size * 16)
        OutputStreamWriter(GZIPOutputStream(bytes, 64 * 1024), Charsets.UTF_8).buffered(64 * 1024)
            .use { w ->
                w.append(reader.header).append('\n')
                reader.writeSorted(w, rows)
            }
        return bytes.toByteArray()
    }
}

/** One row of [Constants.ColdStorage.MANIFEST_TABLE]: describes one uploaded file. */
@Serializable
data class ColdStorageFileRow(
    val path: String,
    val uuid: String,
    val sensor: String,
    @SerialName("first_local_id") val firstLocalId: Long,
    @SerialName("last_local_id") val lastLocalId: Long,
    @SerialName("row_count") val rowCount: Int,
    @Serializable(with = EpochMillisIsoSerializer::class)
    @SerialName("min_timestamp") val minTimestamp: Long,
    @Serializable(with = EpochMillisIsoSerializer::class)
    @SerialName("max_timestamp") val maxTimestamp: Long,
    @SerialName("byte_size") val byteSize: Long,
    val columns: String,
    val format: String
)
