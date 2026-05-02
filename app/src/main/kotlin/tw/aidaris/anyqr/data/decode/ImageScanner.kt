package tw.aidaris.anyqr.data.decode

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import tw.aidaris.anyqr.ui.scanner.toInput

@Singleton
class ImageScanner @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val scanner = BarcodeScanning.getClient()

    suspend fun scan(uri: Uri): List<BarcodeInput> = suspendCancellableCoroutine { cont ->
        val img = InputImage.fromFilePath(ctx, uri)
        scanner.process(img)
            .addOnSuccessListener { results ->
                cont.resume(
                    results.filter { !it.rawValue.isNullOrEmpty() }.map { it.toInput() }
                )
            }
            .addOnFailureListener { cont.resume(emptyList()) }
    }
}
