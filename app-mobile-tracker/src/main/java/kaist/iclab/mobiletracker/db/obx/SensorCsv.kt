package kaist.iclab.mobiletracker.db.obx

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.encoding.AbstractEncoder
import kotlinx.serialization.encoding.CompositeEncoder
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule

/**
 * The one way sensor entities become CSV — cold-storage files and the manual data export both use
 * it. Driven by each entity's `@Serializable` descriptor, so a new sensor needs no CSV code, the
 * escaping is the same for every sensor, and column names are identical to the Postgres tables
 * (the entities' `@SerialName`s). This replaced per-entity hand-written `toCsvRow()` methods,
 * several of which left strings unquoted (Bluetooth names, media file names, the comma-joined
 * `transportTypes`), so one comma in a device name shifted every later column.
 *
 * Cell encoding:
 *  - numbers/booleans as-is; strings quoted only when they contain `,` `"` CR or LF
 *  - `null` as an empty cell; an empty string as `""`, so the two stay distinguishable
 *  - epoch-millis fields ([EpochMillisIsoSerializer]) as the raw millis, not ISO text
 *  - lists, arrays and JSON-valued fields as their JSON text in one quoted cell
 *
 * [excludedColumns] are left out entirely (see [COLD_STORAGE_EXCLUDED_COLUMNS]).
 */
@OptIn(ExperimentalSerializationApi::class)
class SensorCsv<T>(
    private val serializer: KSerializer<T>,
    excludedColumns: Set<String> = emptySet()
) {
    companion object {
        /**
         * Dropped from cold-storage files: `event_id` is a random UUID per row (the widest column,
         * and incompressible) and `uuid` is constant per file and already in the object path.
         */
        val COLD_STORAGE_EXCLUDED_COLUMNS = setOf("event_id", "uuid")
    }

    private val descriptor: SerialDescriptor = serializer.descriptor

    private val included = BooleanArray(descriptor.elementsCount) {
        descriptor.getElementName(it) !in excludedColumns
    }

    /** Header line (no trailing newline). */
    val header: String = (0 until descriptor.elementsCount)
        .filter { included[it] }
        .joinToString(",") { descriptor.getElementName(it) }

    /** Appends one row for [value] to [out] (no trailing newline). */
    fun appendRow(out: Appendable, value: T) {
        RowEncoder(out).encodeSerializableValue(serializer, value)
    }

    fun row(value: T): String = StringBuilder(64).also { appendRow(it, value) }.toString()

    private inner class RowEncoder(private val out: Appendable) : AbstractEncoder() {
        override val serializersModule: SerializersModule = EmptySerializersModule()
        private var depth = 0
        private var firstCell = true

        override fun beginStructure(descriptor: SerialDescriptor): CompositeEncoder {
            check(depth == 0) { "Nested structures are written as JSON cells, not columns" }
            depth++
            return this
        }

        override fun endStructure(descriptor: SerialDescriptor) {
            depth--
        }

        /** Starts a cell for [index], or returns false so the generated serializer skips it. */
        override fun encodeElement(descriptor: SerialDescriptor, index: Int): Boolean {
            if (!included[index]) return false
            if (!firstCell) out.append(',')
            firstCell = false
            return true
        }

        override fun <V> encodeSerializableElement(
            descriptor: SerialDescriptor,
            index: Int,
            serializer: SerializationStrategy<V>,
            value: V
        ) {
            if (encodeElement(descriptor, index)) writeCell(serializer, value)
        }

        override fun <V : Any> encodeNullableSerializableElement(
            descriptor: SerialDescriptor,
            index: Int,
            serializer: SerializationStrategy<V>,
            value: V?
        ) {
            // null stays an empty cell.
            if (encodeElement(descriptor, index) && value != null) writeCell(serializer, value)
        }

        private fun <V> writeCell(serializer: SerializationStrategy<V>, value: V) {
            val kind = serializer.descriptor.kind
            when {
                serializer === EpochMillisIsoSerializer -> out.append((value as Long).toString())
                kind is PrimitiveKind || kind == SerialKind.ENUM ->
                    serializer.serialize(this, value)

                else -> appendQuoted(SupabaseJson.encodeToString(serializer, value))
            }
        }

        override fun encodeNull() = Unit
        override fun encodeBoolean(value: Boolean) { out.append(if (value) "true" else "false") }
        override fun encodeByte(value: Byte) { out.append(value.toString()) }
        override fun encodeShort(value: Short) { out.append(value.toString()) }
        override fun encodeInt(value: Int) { out.append(value.toString()) }
        override fun encodeLong(value: Long) { out.append(value.toString()) }
        override fun encodeFloat(value: Float) { out.append(value.toString()) }
        override fun encodeDouble(value: Double) { out.append(value.toString()) }
        override fun encodeChar(value: Char) = encodeString(value.toString())
        override fun encodeEnum(enumDescriptor: SerialDescriptor, index: Int) =
            encodeString(enumDescriptor.getElementName(index))

        override fun encodeString(value: String) {
            if (value.isEmpty()) {
                out.append("\"\"")
            } else if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                appendQuoted(value)
            } else {
                out.append(value)
            }
        }

        private fun appendQuoted(value: String) {
            out.append('"')
            for (c in value) {
                if (c == '"') out.append('"')
                out.append(c)
            }
            out.append('"')
        }
    }
}
