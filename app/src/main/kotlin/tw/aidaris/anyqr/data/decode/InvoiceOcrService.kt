package tw.aidaris.anyqr.data.decode

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Uses ML Kit text recognition to find Taiwan invoice numbers (字軌+8位數字)
 * in a still image. Useful for traditional paper receipts that don't print
 * QR / barcode.
 */
@Singleton
class InvoiceOcrService @Inject constructor(
    @ApplicationContext private val ctx: Context,
) {
    private val recognizer =
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

    /** "TW 04601143" / "TW04601143" / "TW-04601143" all match. */
    private val invoiceNumberRegex = Regex("""\b([A-Z]{2})[\s\-]?(\d{8})\b""")

    /** Returns canonicalised invoice numbers (字軌+8數字, no separator) found in [uri]. */
    suspend fun extractInvoiceNumbers(uri: Uri): List<String> = suspendCancellableCoroutine { cont ->
        val img = runCatching { InputImage.fromFilePath(ctx, uri) }.getOrNull()
        if (img == null) { cont.resume(emptyList()); return@suspendCancellableCoroutine }
        recognizer.process(img)
            .addOnSuccessListener { result ->
                val text = result.text
                val numbers = invoiceNumberRegex.findAll(text)
                    .map { it.groupValues[1] + it.groupValues[2] }
                    .distinct()
                    .toList()
                cont.resume(numbers)
            }
            .addOnFailureListener { cont.resume(emptyList()) }
    }
}
