package kaist.iclab.mobiletracker.benchmark

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.objectbox.BoxStore
import kaist.iclab.mobiletracker.db.entity.MyObjectBox
import kaist.iclab.mobiletracker.db.entity.watch.AccelerometerEntity
import kaist.iclab.mobiletracker.db.entity.watch.AccelerometerEntity_
import kaist.iclab.mobiletracker.db.obx.SupabaseJson
import kaist.iclab.mobiletracker.db.obx.SensorStore
import kaist.iclab.mobiletracker.db.obx.SensorCsv
import kaist.iclab.mobiletracker.db.obx.SensorCsvReader
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

/**
 * Measures what writing sensor data out as cold-storage files would cost on a real phone, and how
 * that compares with the existing CSV export (offset paging) and the current upload's JSON encoding.
 *
 * Runs against a throwaway ObjectBox store in the test's cache dir — never the app's own database.
 * Results go to logcat under tag [TAG] and to `results.txt` in that cache dir.
 *
 * Run with:
 *   adb shell am instrument -w -e class kaist.iclab.mobiletracker.benchmark.ColdStorageBenchmark \
 *     kaist.iclab.trackerSystem.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class ColdStorageBenchmark {

    private companion object {
        const val TAG = "ColdStorageBench"

        /** ~2.8 h of 100 Hz accelerometer data. */
        const val ROW_COUNT = 1_000_000
        const val CHUNK_SIZE = 50_000
        const val EXPORT_PAGE_SIZE = 1_000
        const val OFFSET_EXPORT_BUDGET_MS = 120_000L
        const val INSERT_BATCH = 10_000
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val workDir = File(context.cacheDir, "cold-storage-bench")
    private val dbDir = File(workDir, "objectbox")
    private val outDir = File(workDir, "out")
    private val report = StringBuilder()

    private lateinit var boxStore: BoxStore
    private lateinit var store: SensorStore<AccelerometerEntity>

    @Before
    fun setUp() {
        workDir.deleteRecursively()
        dbDir.mkdirs()
        boxStore = MyObjectBox.builder()
            .directory(dbDir)
            .maxSizeInKByte(4L * 1024 * 1024)
            .build()
        store = SensorStore(boxStore, AccelerometerEntity::class.java)
    }

    @After
    fun tearDown() {
        File(workDir, "results.txt").writeText(report.toString())
        boxStore.close()
        BoxStore.deleteAllFiles(dbDir)
        outDir.deleteRecursively()
    }

    @Test
    fun run() {
        val insertMs = timed { populate() }
        log("Populated $ROW_COUNT rows in $insertMs ms (DB ${dirSize(dbDir) / 1_048_576} MB)")
        log("")

        // Warm-up pass so the first measured variant doesn't also pay for JIT/page-cache warm-up.
        idCursorPass { }

        log("== 1. Single-page cost vs offset (does the timestamp index help ordering?) ==")
        val offsets = listOf(0, ROW_COUNT / 2, ROW_COUNT - EXPORT_PAGE_SIZE)
        for (order in listOf("timestamp (export query)", "id", "none")) {
            val line = offsets.joinToString("  ") { off -> "offset=$off: ${pageMs(order, off)} ms" }
            log("order by $order -> $line")
        }
        log("")

        log("== 2. Old export loop: offset paging + CSV (budget ${OFFSET_EXPORT_BUDGET_MS / 1000}s) ==")
        offsetPagedExport()
        log("")

        log("== 3. Id-cursor passes over all $ROW_COUNT rows, $CHUNK_SIZE-row chunks (2 runs each) ==")
        repeat(2) { run ->
            log("-- run ${run + 1}")
            variant("read only") { idCursorPass { } }
            variant("read + JSON encode (current upload serializer)") {
                idCursorPass { chunk ->
                    for (e in chunk) {
                        SupabaseJson.encodeToString(AccelerometerEntity.serializer(), e)
                    }
                }
            }
            variant("cold upload path (chunk, sort, gzip per file)") { coldUploadPass() }
            variant("data export path (all columns, one CSV file)") { exportPass() }
        }
    }

    // ---- data ---------------------------------------------------------------------------------

    /**
     * 100 Hz samples in insertion order, except that every ~20k rows a 1,000-row block arrives
     * whose timestamps are a minute older — like a watch BLE reconnect delivering backfill.
     */
    private fun populate() {
        val rnd = Random(42)
        val box = boxStore.boxFor(AccelerometerEntity::class.java)
        val userUuid = UUID.randomUUID().toString()
        val start = 1_766_000_000_000L
        var ts = start
        var inserted = 0
        val batch = ArrayList<AccelerometerEntity>(INSERT_BATCH)
        while (inserted < ROW_COUNT) {
            val backfill = inserted > 0 && inserted % 20_000 == 0
            val n = if (backfill) 1_000 else 1
            var bts = ts - 60_000
            repeat(n) {
                val t = if (backfill) bts.also { bts += 10 } else ts.also { ts += 10 }
                batch += AccelerometerEntity(
                    eventId = UUID.randomUUID().toString(),
                    uuid = userUuid,
                    received = t + rnd.nextLong(0, 2_000),
                    timestamp = t,
                    x = rnd.nextFloat() * 20 - 10,
                    y = rnd.nextFloat() * 20 - 10,
                    z = rnd.nextFloat() * 20 - 10
                )
            }
            inserted += n
            if (batch.size >= INSERT_BATCH || inserted >= ROW_COUNT) {
                box.put(batch)
                batch.clear()
            }
        }
    }

    // ---- variants -----------------------------------------------------------------------------

    private fun pageMs(order: String, offset: Int): Long {
        val box = boxStore.boxFor(AccelerometerEntity::class.java)
        return timed {
            val b = box.query().greaterOrEqual(AccelerometerEntity_.timestamp, 0L)
            when (order) {
                "id" -> b.order(AccelerometerEntity_.id)
                "none" -> Unit
                else -> b.order(AccelerometerEntity_.timestamp, 0)
            }
            b.build().use { it.find(offset.toLong(), EXPORT_PAGE_SIZE.toLong()) }
        }
    }

    /** The export loop before it moved to SensorCsvReader: offset paging, stopped after a budget. */
    private fun offsetPagedExport() {
        outDir.mkdirs()
        val file = File(outDir, "export.csv")
        val csv = SensorCsv(AccelerometerEntity.serializer())
        val begin = System.nanoTime()
        var rows = 0
        var offset = 0
        val pageTimes = mutableListOf<Pair<Int, Long>>()
        file.bufferedWriter().use { writer ->
            writer.write(csv.header)
            writer.write("\n")
            while (offset < ROW_COUNT && elapsedMs(begin) < OFFSET_EXPORT_BUDGET_MS) {
                val p0 = System.nanoTime()
                val records = store.recordsAfter(0L, true, EXPORT_PAGE_SIZE, offset)
                if (records.isEmpty()) break
                for (r in records) {
                    csv.appendRow(writer, r)
                    writer.write("\n")
                }
                if ((offset / EXPORT_PAGE_SIZE) % 25 == 0) pageTimes += offset to elapsedMs(p0)
                rows += records.size
                offset += EXPORT_PAGE_SIZE
            }
        }
        val ms = elapsedMs(begin)
        log("exported $rows / $ROW_COUNT rows in $ms ms (${rate(rows, ms)})")
        log("page time by offset: " + pageTimes.joinToString { "${it.first}:${it.second}ms" })
        file.delete()
    }

    private fun idCursorPass(onChunk: (List<AccelerometerEntity>) -> Unit): Int {
        var cursor = 0L
        var rows = 0
        while (true) {
            val chunk = store.recordsWithIdAfter(cursor, CHUNK_SIZE)
            if (chunk.isEmpty()) break
            onChunk(chunk)
            rows += chunk.size
            cursor = chunk.last().id
        }
        return rows
    }

    private var lastBytes = -1L

    /** What ColdStorageUploader does: one gzipped, timestamp-sorted file per reader chunk. */
    private fun coldUploadPass() {
        outDir.deleteRecursively()
        outDir.mkdirs()
        val reader = SensorCsvReader(store, AccelerometerEntity.serializer(), SensorCsv.COLD_STORAGE_EXCLUDED_COLUMNS)
        var bytes = 0L
        var cursor = 0L
        while (true) {
            val rows = reader.read(cursor)
            if (rows.isEmpty()) break
            val file = File(outDir, "${rows.first().id}-${rows.last().id}.csv.gz")
            val out = GZIPOutputStream(BufferedOutputStream(FileOutputStream(file), 64 * 1024), 64 * 1024)
            BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8), 64 * 1024).use { w ->
                w.append(reader.header).append('\n')
                reader.writeSorted(w, rows)
            }
            bytes += file.length()
            cursor = rows.last().id
        }
        lastBytes = bytes
    }

    /** What DataExportHelper does per sensor: every column, one uncompressed CSV file. */
    private fun exportPass() {
        outDir.deleteRecursively()
        outDir.mkdirs()
        val file = File(outDir, "export.csv")
        val reader = SensorCsvReader(store, AccelerometerEntity.serializer())
        file.bufferedWriter(Charsets.UTF_8, 64 * 1024).use { reader.writeAll(it) }
        lastBytes = file.length()
    }

    private fun variant(name: String, block: () -> Any) {
        lastBytes = -1L
        val ms = timed { block() }
        val size = if (lastBytes >= 0) ", ${lastBytes / 1_048_576} MB on disk" else ""
        log(String.format("%-48s %7d ms  (%s%s)", name, ms, rate(ROW_COUNT, ms), size))
        outDir.deleteRecursively()
    }

    // ---- helpers ------------------------------------------------------------------------------

    private inline fun timed(block: () -> Unit): Long {
        val t0 = System.nanoTime()
        block()
        return elapsedMs(t0)
    }

    private fun elapsedMs(t0: Long) = (System.nanoTime() - t0) / 1_000_000

    private fun rate(rows: Int, ms: Long) =
        if (ms == 0L) "-" else "${rows * 1000L / ms} rows/s"

    private fun dirSize(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun log(line: String) {
        Log.i(TAG, line)
        report.appendLine(line)
    }
}
