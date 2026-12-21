package kaist.iclab.mobiletracker.db.obx

import kaist.iclab.mobiletracker.db.entity.BaseEntity
import kotlinx.serialization.KSerializer

/** One row already encoded as CSV, with what's needed to order and range it. */
class EncodedRow(val timestamp: Long, val id: Long, val csv: String)

/**
 * Reads one sensor's rows out of its [SensorStore] as CSV, in chunks: rows are taken in ObjectBox
 * id (insertion) order — a single linear pass, unlike offset paging, which re-reads everything
 * before the offset on every page — and each chunk is then sorted by timestamp. Shared by the
 * cold-storage upload (one file per chunk) and the manual data export (all chunks into one file).
 *
 * Insertion order is what keeps late watch backfill (old timestamps, new ids) from being skipped,
 * so ordering is only guaranteed within a chunk: where a backfill landed, consecutive chunks can
 * overlap in time.
 */
class SensorCsvReader<T : BaseEntity>(
    val store: SensorStore<T>,
    serializer: KSerializer<T>,
    excludedColumns: Set<String> = emptySet()
) {
    companion object {
        /**
         * Max rows per chunk: ~42 minutes of 100 Hz data, ~6 MB gzipped. Measured on a Galaxy S23+
         * (ChunkSizeBenchmark): a chunk in flight costs ~0.18 MB of heap per 1k rows over a ~55 MB
         * baseline, against a 256 MB app heap limit — fine one sensor at a time, which is how cold
         * uploads run. Larger chunks were no faster, and a 12 MB file risks the 60 s request
         * timeout on a weak (~1 Mbps) connection.
         */
        const val CHUNK_MAX_ROWS = 250_000

        /** Max uncompressed CSV characters per chunk, for sensors with very wide rows. */
        const val CHUNK_MAX_CHARS = 16 * 1024 * 1024

        /** Rows fetched from ObjectBox per query while assembling a chunk. */
        private const val READ_PAGE_SIZE = 5_000

        private val BY_TIME = compareBy<EncodedRow> { it.timestamp }.thenBy { it.id }
    }

    private val csv = SensorCsv(serializer, excludedColumns)

    /** Header line (no trailing newline). */
    val header: String get() = csv.header

    /**
     * Rows with [afterId] < id <= [upToId] in id order, encoded, stopping once [maxRows] rows or
     * [maxChars] CSV characters are reached (the row crossing [maxChars] is included). The last
     * element has the highest id, so it is the cursor to continue from.
     */
    fun read(
        afterId: Long,
        upToId: Long = Long.MAX_VALUE,
        maxRows: Int = CHUNK_MAX_ROWS,
        maxChars: Int = CHUNK_MAX_CHARS
    ): List<EncodedRow> {
        val out = ArrayList<EncodedRow>()
        var chars = 0L
        var cursor = afterId
        while (out.size < maxRows && chars < maxChars) {
            val page = store.recordsWithIdInRange(cursor, upToId, minOf(READ_PAGE_SIZE, maxRows - out.size))
            if (page.isEmpty()) break
            for (e in page) {
                val row = csv.row(e)
                out += EncodedRow(e.timestamp, e.id, row)
                chars += row.length
                cursor = e.id
                if (chars >= maxChars) break
            }
        }
        return out
    }

    /** Whether [rows], as returned by [read], hit a size cap (more rows may follow). */
    fun isFull(rows: List<EncodedRow>): Boolean =
        rows.size >= CHUNK_MAX_ROWS || rows.sumOf { it.csv.length.toLong() } >= CHUNK_MAX_CHARS

    /** Writes [rows] sorted by timestamp, one per line (no header). */
    fun writeSorted(out: Appendable, rows: List<EncodedRow>) {
        for (r in rows.sortedWith(BY_TIME)) {
            out.append(r.csv).append('\n')
        }
    }

    /**
     * Writes the header and every row, chunk by chunk, each chunk sorted by timestamp.
     * @return how many rows were written
     */
    fun writeAll(out: Appendable): Int {
        out.append(header).append('\n')
        var cursor = 0L
        var total = 0
        while (true) {
            val rows = read(cursor)
            if (rows.isEmpty()) break
            writeSorted(out, rows)
            total += rows.size
            cursor = rows.last().id
        }
        return total
    }

    /** Whether the first row after [afterId] was received at least [ageMs] before [now]. */
    fun oldestIsOlderThan(afterId: Long, ageMs: Long, now: Long): Boolean {
        val first = store.recordsWithIdAfter(afterId, 1).firstOrNull() ?: return false
        val at = if (first.received > 0) first.received else first.timestamp
        return now - at >= ageMs
    }
}
