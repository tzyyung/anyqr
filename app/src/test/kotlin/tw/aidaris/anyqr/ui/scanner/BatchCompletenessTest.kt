package tw.aidaris.anyqr.ui.scanner

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import tw.aidaris.anyqr.data.db.ScanEntity
import java.time.Instant
import java.util.UUID

class BatchCompletenessTest {

    private fun scan(rawText: String, parsedData: String? = null) = ScanEntity(
        id = UUID.randomUUID(),
        rawText = rawText,
        format = "QR_CODE",
        parsedType = "TEXT",
        parsedData = parsedData,
        note = null,
        imageUri = null,
        pinned = false,
        createdAt = Instant.now(),
    )

    @Test
    fun emptyBatch() {
        assertThat(BatchCompletenessAnalyzer.analyze(emptyList()).status)
            .isEqualTo(CompletenessStatus.EMPTY)
    }

    @Test
    fun urlIsTriviallyComplete() {
        val r = BatchCompletenessAnalyzer.analyze(listOf(scan("https://example.com")))
        assertThat(r.status).isEqualTo(CompletenessStatus.COMPLETE)
    }

    @Test
    fun paperInvoiceWithoutPeriodIsPartial() {
        val s = scan("TW04601143", parsedData = """{"kind":"paper"}""")
        val r = BatchCompletenessAnalyzer.analyze(listOf(s))
        assertThat(r.status).isEqualTo(CompletenessStatus.PARTIAL)
    }

    @Test
    fun paperInvoiceWithPeriodIsComplete() {
        val s = scan("TW04601143", parsedData = """{"periodCode":"11406","kind":"paper"}""")
        val r = BatchCompletenessAnalyzer.analyze(listOf(s))
        assertThat(r.status).isEqualTo(CompletenessStatus.COMPLETE)
        assertThat(r.suggestedTagName).isEqualTo("發票")
    }

    @Test
    fun rightQrAloneIsPartial() {
        val r = BatchCompletenessAnalyzer.analyze(listOf(scan("**鉛筆:1:50")))
        assertThat(r.status).isEqualTo(CompletenessStatus.PARTIAL)
    }

    @Test
    fun newInvoiceLeftWithFewerActualItemsIsPartial() {
        // declared = 4, actual from left = 1 → partial
        val left = "AB12345678" + "1130601" + "9876" + "00000064" + "00000064" +
            "00000000" + "12345678" + "ABCDABCDABCDABCDABCDABCD" +
            ":**********:1:4:1:鉛筆:1:50"
        val r = BatchCompletenessAnalyzer.analyze(listOf(scan(left)))
        assertThat(r.status).isEqualTo(CompletenessStatus.PARTIAL)
        assertThat(r.label).contains("1/4")
    }

    @Test
    fun newInvoiceLeftPlusRightCompletesIt() {
        val left = "AB12345678" + "1130601" + "9876" + "00000064" + "00000064" +
            "00000000" + "12345678" + "ABCDABCDABCDABCDABCDABCD" +
            ":**********:1:3:1:鉛筆:1:50"
        val right = "**橡皮擦:1:14:筆記本:1:30"
        val r = BatchCompletenessAnalyzer.analyze(listOf(scan(left), scan(right)))
        assertThat(r.status).isEqualTo(CompletenessStatus.COMPLETE)
        assertThat(r.suggestedTagName).isEqualTo("發票")
    }
}
