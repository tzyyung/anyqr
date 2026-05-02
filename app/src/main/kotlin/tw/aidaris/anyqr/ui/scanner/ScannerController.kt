package tw.aidaris.anyqr.ui.scanner

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import tw.aidaris.anyqr.data.decode.BarcodeInput
import java.util.concurrent.Executors

class ScannerController(
    /** Called for each accepted detection with its bounding box in PreviewView coordinates. */
    private val onBarcode: (BarcodeInput, RectF?) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().build())
    private var controller: LifecycleCameraController? = null

    fun bind(ctx: Context, owner: LifecycleOwner, view: PreviewView) {
        val mainExecutor = ContextCompat.getMainExecutor(ctx)
        val analyzer = MlKitAnalyzer(
            listOf(scanner),
            ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
            mainExecutor,
        ) { result ->
            val barcodes = result.getValue(scanner) ?: return@MlKitAnalyzer
            // Pick the largest detected barcode in the frame — that's almost always the one
            // the user is aiming at.
            val target = barcodes
                .filter { !it.rawValue.isNullOrEmpty() }
                .maxByOrNull { it.boundingBox?.area() ?: 0 }
                ?: return@MlKitAnalyzer
            val rectF = target.boundingBox?.let {
                RectF(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())
            }
            onBarcode(target.toInput(), rectF)
        }
        val c = LifecycleCameraController(ctx).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setImageAnalysisAnalyzer(executor, analyzer)
            bindToLifecycle(owner)
        }
        controller = c
        view.controller = c
    }

    fun close() {
        controller?.unbind()
        controller = null
        executor.shutdown()
        scanner.close()
    }
}

private fun Rect.area(): Int = width().toLong().times(height().toLong()).toInt().coerceAtLeast(0)

internal fun Barcode.toInput(): BarcodeInput {
    val structured: BarcodeInput.Structured? = when (valueType) {
        Barcode.TYPE_URL -> url?.let { BarcodeInput.Structured.Url(it.url ?: "", it.title) }
        Barcode.TYPE_EMAIL -> email?.let {
            BarcodeInput.Structured.Email(it.address ?: "", it.subject, it.body)
        }
        Barcode.TYPE_PHONE -> phone?.let { BarcodeInput.Structured.Phone(it.number ?: "") }
        Barcode.TYPE_WIFI -> wifi?.let {
            BarcodeInput.Structured.Wifi(it.ssid, it.password, it.encryptionType.toString())
        }
        Barcode.TYPE_GEO -> geoPoint?.let { BarcodeInput.Structured.Geo(it.lat, it.lng) }
        Barcode.TYPE_CONTACT_INFO -> contactInfo?.let { c ->
            BarcodeInput.Structured.VCard(
                name = c.name?.formattedName,
                org = c.organization,
                title = c.title,
                phones = c.phones.mapNotNull { it.number },
                emails = c.emails.mapNotNull { it.address },
            )
        }
        else -> null
    }
    return BarcodeInput(
        rawText = rawValue ?: "",
        format = format,
        valueType = valueType,
        structured = structured,
    )
}
