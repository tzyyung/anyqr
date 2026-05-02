package tw.aidaris.anyqr.data.decode

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScanDecoderTest {
    private val decoder = ScanDecoder()

    @Test
    fun plainTextDecodedAsText() {
        val r = decoder.decode(BarcodeInput("hello world", ScanDecoder.FORMAT_QR_CODE, valueType = 1))
        assertThat(r.parsedType).isEqualTo(ParsedType.TEXT)
        assertThat(r.parsedDataJson).isNull()
        assertThat(r.format).isEqualTo(ScanFormat.QR_CODE)
    }

    @Test
    fun urlStructuredYieldsUrlJson() {
        val r = decoder.decode(
            BarcodeInput(
                "https://example.com", ScanDecoder.FORMAT_QR_CODE, 8,
                BarcodeInput.Structured.Url("https://example.com", "Example"),
            )
        )
        assertThat(r.parsedType).isEqualTo(ParsedType.URL)
        assertThat(r.parsedDataJson).contains("\"url\":\"https://example.com\"")
        assertThat(r.parsedDataJson).contains("\"title\":\"Example\"")
    }

    @Test
    fun vcardWithSpecialCharsEscapesJsonProperly() {
        val r = decoder.decode(
            BarcodeInput(
                "BEGIN:VCARD...", ScanDecoder.FORMAT_QR_CODE, 1,
                BarcodeInput.Structured.VCard(
                    name = "王 \"小\"明",
                    org = "Aidaris\nInc",
                    title = null,
                    phones = listOf("0912"),
                    emails = listOf("a@b.com"),
                ),
            )
        )
        assertThat(r.parsedType).isEqualTo(ParsedType.VCARD)
        assertThat(r.parsedDataJson).contains("\\\"小\\\"")
        assertThat(r.parsedDataJson).contains("\\nInc")
    }

    @Test
    fun ean13MapsFormatCorrectly() {
        val r = decoder.decode(BarcodeInput("4710265848112", ScanDecoder.FORMAT_EAN_13, 1))
        assertThat(r.format).isEqualTo(ScanFormat.EAN_13)
        assertThat(r.parsedType).isEqualTo(ParsedType.TEXT)
    }
}
