package tw.aidaris.anyqr.data.encode

import com.google.zxing.LuminanceSource
import com.google.zxing.common.BitMatrix

/** Lets ZXing's reader pipeline read straight from a writer's BitMatrix. JVM-only. */
class BitMatrixLuminanceSource(private val matrix: BitMatrix) :
    LuminanceSource(matrix.width, matrix.height) {

    private val data: ByteArray = ByteArray(matrix.width * matrix.height).apply {
        for (y in 0 until matrix.height) {
            val offset = y * matrix.width
            for (x in 0 until matrix.width) {
                this[offset + x] = if (matrix[x, y]) 0x00 else 0xFF.toByte()
            }
        }
    }

    override fun getRow(y: Int, row: ByteArray?): ByteArray {
        val out = row?.takeIf { it.size >= width } ?: ByteArray(width)
        System.arraycopy(data, y * width, out, 0, width)
        return out
    }

    override fun getMatrix(): ByteArray = data
}
