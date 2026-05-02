package tw.aidaris.anyqr.ui.scanner

import android.annotation.SuppressLint
import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import tw.aidaris.anyqr.data.decode.BarcodeInput
import java.util.concurrent.Executors
import kotlin.math.hypot

class ScannerController(
    /**
     * Called for each accepted detection. The [centerOffset] is normalised to [-1, 1]
     * relative to the image center on the analysis frame's longer axis — useful only as
     * a "how centered was the QR?" heuristic. Currently unused by the screen, kept for
     * potential future cropping/zoom logic.
     */
    private val onBarcode: (BarcodeInput) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().build())

    @SuppressLint("UnsafeOptInUsageError")
    fun bind(ctx: Context, owner: LifecycleOwner, view: PreviewView) {
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = view.surfaceProvider
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().also { ia ->
                    ia.setAnalyzer(executor) { proxy -> onAnalyze(proxy) }
                }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun onAnalyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null) {
            proxy.close()
            return
        }
        val rotation = proxy.imageInfo.rotationDegrees
        val img = InputImage.fromMediaImage(media, rotation)
        scanner.process(img)
            .addOnSuccessListener { barcodes ->
                val candidates = barcodes.filter { !it.rawValue.isNullOrEmpty() }
                if (candidates.isEmpty()) return@addOnSuccessListener
                // Pick the barcode whose box center is closest to the image center.
                // Image axes after rotation: width = (rotation in 90/270) ? proxy.height : proxy.width.
                val rotated = rotation == 90 || rotation == 270
                val w = if (rotated) proxy.height else proxy.width
                val h = if (rotated) proxy.width else proxy.height
                val cx = w / 2f
                val cy = h / 2f
                val target = candidates.minBy { b ->
                    val box = b.boundingBox
                    if (box == null) Float.MAX_VALUE
                    else hypot(box.exactCenterX() - cx, box.exactCenterY() - cy)
                }
                onBarcode(target.toInput())
            }
            .addOnCompleteListener { proxy.close() }
    }

    fun close() {
        executor.shutdown()
        scanner.close()
    }
}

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
