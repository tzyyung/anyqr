package tw.aidaris.anyqr.data.encode

import com.google.common.truth.Truth.assertThat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.common.BitMatrix
import org.junit.Test

class QrEncoderTest {
    private val encoder = QrEncoder()

    @Test
    fun roundtripDecodesToOriginalText() {
        val text = "https://aidaris.tw/menu/123?seat=A1"
        val matrix = encoder.encodeMatrix(text, 256)
        val decoded = decode(matrix)
        assertThat(decoded).isEqualTo(text)
    }

    @Test
    fun roundtripWithUtf8Chars() {
        val text = "票卷-臺北車站-12:34"
        val matrix = encoder.encodeMatrix(text, 256)
        val decoded = decode(matrix)
        assertThat(decoded).isEqualTo(text)
    }

    private fun decode(matrix: BitMatrix): String {
        val source = BitMatrixLuminanceSource(matrix)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return MultiFormatReader().decode(bitmap).text
    }
}
