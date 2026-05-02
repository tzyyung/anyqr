package tw.aidaris.anyqr.data.export

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import tw.aidaris.anyqr.data.db.ScanEntity
import java.time.Instant
import java.util.UUID

class CsvExporterTest {
    private val exporter = CsvExporter()

    @Test
    fun headerIsFirstLine() {
        val csv = String(exporter.toBytes(emptyList()), Charsets.UTF_8)
        assertThat(csv.lines().first()).isEqualTo("timestamp,format,parsed_type,raw_text,note,tags")
    }

    @Test
    fun singleRowSerializesAllFields() {
        val scan = ScanEntity(
            id = UUID.randomUUID(), rawText = "TKT-1", format = "QR_CODE", parsedType = "TEXT",
            parsedData = null, note = "備註", imageUri = null, pinned = false,
            createdAt = Instant.parse("2026-05-02T12:00:00Z"),
        )
        val csv = String(exporter.toBytes(listOf(ExportRow(scan, listOf("用餐")))), Charsets.UTF_8)
        assertThat(csv).contains("TKT-1")
        assertThat(csv).contains("用餐")
        assertThat(csv).contains("備註")
        assertThat(csv).contains("QR_CODE")
    }

    @Test
    fun fieldsWithCommasAndQuotesGetRfc4180Escaped() {
        val scan = ScanEntity(
            id = UUID.randomUUID(),
            rawText = """店家："小王"，地址""",
            format = "QR_CODE", parsedType = "TEXT", parsedData = null,
            note = "first line\nsecond, with comma",
            imageUri = null, pinned = false,
            createdAt = Instant.parse("2026-05-02T12:00:00Z"),
        )
        val csv = String(exporter.toBytes(listOf(ExportRow(scan, emptyList()))), Charsets.UTF_8)
        assertThat(csv).contains("\"店家：\"\"小王\"\"，地址\"")
        assertThat(csv).contains("\"first line\nsecond, with comma\"")
    }

    @Test
    fun multipleTagsJoinedByPipe() {
        val scan = ScanEntity(
            UUID.randomUUID(), "X", "QR_CODE", "TEXT", null, null, null, false,
            Instant.parse("2026-05-02T12:00:00Z"),
        )
        val csv = String(
            exporter.toBytes(listOf(ExportRow(scan, listOf("用餐", "票卷")))),
            Charsets.UTF_8,
        )
        assertThat(csv).contains("用餐|票卷")
    }
}
