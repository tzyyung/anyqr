package tw.aidaris.anyqr.data.export

import tw.aidaris.anyqr.data.db.ScanEntity
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Snapshot of a scan ready to be serialized: scan + names of its tags. */
data class ExportRow(val scan: ScanEntity, val tagNames: List<String>)

@Singleton
class CsvExporter @Inject constructor() {
    private val tsFormatter: DateTimeFormatter = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    private val header = "timestamp,format,parsed_type,raw_text,note,tags"

    fun toBytes(rows: List<ExportRow>): ByteArray = buildString {
        append(header).append('\n')
        rows.forEach { row ->
            append(escape(tsFormatter.format(row.scan.createdAt))).append(',')
            append(escape(row.scan.format)).append(',')
            append(escape(row.scan.parsedType)).append(',')
            append(escape(row.scan.rawText)).append(',')
            append(escape(row.scan.note ?: "")).append(',')
            append(escape(row.tagNames.joinToString("|")))
            append('\n')
        }
    }.toByteArray(Charsets.UTF_8)

    fun writeTo(rows: List<ExportRow>, output: OutputStream) {
        output.write(toBytes(rows))
        output.flush()
    }

    /** RFC 4180 escaping: wrap in quotes if field contains [ , " \n \r ], double inner quotes. */
    private fun escape(field: String): String {
        if (field.indexOfAny(charArrayOf(',', '"', '\n', '\r')) < 0) return field
        return "\"" + field.replace("\"", "\"\"") + "\""
    }
}

/** Helper to build rows by joining scans with their tag names. */
fun buildExportRows(
    scans: List<ScanEntity>,
    scanIdToTagIds: Map<UUID, List<UUID>>,
    tagIdToName: Map<UUID, String>,
): List<ExportRow> = scans.map { s ->
    val names = (scanIdToTagIds[s.id] ?: emptyList()).mapNotNull { tagIdToName[it] }
    ExportRow(s, names)
}

/** Convenience for a single tag's scans. */
fun List<ScanEntity>.toExportRowsAllSameTag(tagName: String): List<ExportRow> =
    map { ExportRow(it, listOf(tagName)) }

/** Sentinel column header for tests. */
internal val csvHeader = "timestamp,format,parsed_type,raw_text,note,tags"

/** Minimal JVM date formatter trick to make the formatter available for tests deterministically. */
fun fixedTsFormatter(zone: ZoneId): DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)

/** Force-format helper for tests / call sites that care about the exact timestamp. */
fun formatExportTs(instant: Instant, zone: ZoneId): String = fixedTsFormatter(zone).format(instant)
