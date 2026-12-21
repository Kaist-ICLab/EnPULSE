package kaist.iclab.mobiletracker.helpers

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import kaist.iclab.mobiletracker.di.SensorDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Helper class to export all sensor data from the ObjectBox database to a ZIP file containing CSVs.
 * This provides a manual backup flow for researchers.
 *
 * Each sensor's CSV is written by the same [kaist.iclab.mobiletracker.db.obx.SensorCsvReader] the
 * cold-storage upload uses, with every column kept (`event_id` and `uuid` included, as this is a
 * full local backup): the same column names as the Postgres tables, epoch-millis timestamps, and
 * rows sorted by timestamp within each chunk of
 * [kaist.iclab.mobiletracker.db.obx.SensorCsvReader.CHUNK_MAX_ROWS] rows.
 *
 * Holds the application [Context] (injected via DI) so callers such as ViewModels don't need to
 * keep a Context reference of their own.
 */
class DataExportHelper(
    private val context: Context,
    private val descriptors: List<SensorDescriptor<*>>
) {
    companion object {
        private const val TAG = "DataExportHelper"
    }

    /**
     * Export all sensor data to a ZIP file.
     * @return The resulting ZIP File, or null if export failed
     */
    suspend fun exportAllData(): File? = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "data_export_${System.currentTimeMillis()}")
        if (!tempDir.exists() && !tempDir.mkdirs()) {
            Log.e(TAG, "Failed to create temp directory for export")
            return@withContext null
        }

        try {
            val csvFiles = mutableListOf<File>()
            for (descriptor in descriptors) {
                val csvFile = File(tempDir, "${descriptor.sensorId}.csv")

                if (exportSensorToCsv(descriptor, csvFile)) {
                    csvFiles.add(csvFile)
                }
            }

            if (csvFiles.isEmpty()) {
                Log.w(TAG, "No data found to export")
                return@withContext null
            }

            // Create ZIP file in the external files directory
            val exportDir = context.getExternalFilesDir("exports") ?: context.filesDir
            if (!exportDir.exists()) exportDir.mkdirs()

            // Clean up previous export files
            exportDir.listFiles()?.forEach { it.delete() }

            val timestamp =
                SimpleDateFormat("yyyyMMdd_HH:mm:ss", Locale.getDefault()).format(Date())
            val zipFile = File(exportDir, "Data_${timestamp}.zip")
            createZip(csvFiles, zipFile)

            zipFile
        } catch (e: Exception) {
            Log.e(TAG, "Error during data export", e)
            null
        } finally {
            // Cleanup temp files
            tempDir.deleteRecursively()
        }
    }

    /** @return false when the sensor has no data (no file is kept) or the export failed. */
    private fun exportSensorToCsv(descriptor: SensorDescriptor<*>, file: File): Boolean {
        return try {
            val reader = descriptor.toCsvReader()
            if (!reader.store.hasDataWithIdAfter(0L)) return false
            file.bufferedWriter(Charsets.UTF_8, 64 * 1024).use { reader.writeAll(it) }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export sensor ${descriptor.sensorId}", e)
            false
        }
    }

    /**
     * Share an exported ZIP file via Android's share sheet.
     *
     * Uses [FileProvider] to grant read access and launches a chooser. Runs from the application
     * context (with [Intent.FLAG_ACTIVITY_NEW_TASK]) so it can be invoked outside an Activity.
     *
     * @throws Exception if the file cannot be shared; callers are expected to handle failures.
     */
    fun shareZip(file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Mobile Tracker Data Export")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, "Share Data Export")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    private fun createZip(files: List<File>, zipFile: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            files.forEach { file ->
                zos.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
    }
}
