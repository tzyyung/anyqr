package tw.aidaris.anyqr.ui.scanner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RectF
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
import kotlin.math.max

/**
 * Result handed back for each accepted detection.
 * `viewBox` is in PreviewView pixels (top-left origin), already accounting for
 * sensor rotation and FILL_CENTER cropping.
 */
data class DetectedBarcode(val input: BarcodeInput, val viewBox: RectF?)

class ScannerController(
    private val onBarcode: (DetectedBarcode) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().build())
    private var previewView: PreviewView? = null

    @SuppressLint("UnsafeOptInUsageError")
    fun bind(ctx: Context, owner: LifecycleOwner, view: PreviewView) {
        previewView = view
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
        val rawW = proxy.width
        val rawH = proxy.height
        val img = InputImage.fromMediaImage(media, rotation)
        scanner.process(img)
            .addOnSuccessListener { barcodes ->
                val candidates = barcodes.filter { !it.rawValue.isNullOrEmpty() }
                if (candidates.isEmpty()) return@addOnSuccessListener

                // After rotation, "image space" is what the user sees orientation-wise.
                val rotated = rotation == 90 || rotation == 270
                val rotW = if (rotated) rawH else rawW
                val rotH = if (rotated) rawW else rawH
                val cx = rotW / 2f
                val cy = rotH / 2f
                val target = candidates.minBy { b ->
                    val box = b.boundingBox
                    if (box == null) Float.MAX_VALUE
                    else hypot(box.exactCenterX() - cx, box.exactCenterY() - cy)
                }

                val viewBox = target.boundingBox?.let { box ->
                    val pv = previewView
                    if (pv == null || pv.width == 0 || pv.height == 0) null
                    else mapImageBoxToView(
                        rawLeft = box.left.toFloat(),
                        rawTop = box.top.toFloat(),
                        rawRight = box.right.toFloat(),
                        rawBottom = box.bottom.toFloat(),
                        rawW = rawW,
                        rawH = rawH,
                        rotation = rotation,
                        viewW = pv.width,
                        viewH = pv.height,
                    )
                }
                onBarcode(DetectedBarcode(target.toInput(), viewBox))
            }
            .addOnCompleteListener { proxy.close() }
    }

    fun close() {
        previewView = null
        executor.shutdown()
        scanner.close()
    }
}

/**
 * Map a bounding box from raw ImageProxy pixel coordinates to PreviewView pixel coordinates.
 * Handles 0/90/180/270 sensor rotation and PreviewView's default FILL_CENTER scale type
 * (uniform-scale-to-fill, then center-crop). Back camera only — no horizontal mirror.
 */
internal fun mapImageBoxToView(
    rawLeft: Float, rawTop: Float, rawRight: Float, rawBottom: Float,
    rawW: Int, rawH: Int,
    rotation: Int,
    viewW: Int, viewH: Int,
): RectF {
    // Step 1: rotate the box around the image center so the resulting coords match
    // the orientation the user sees in PreviewView.
    val (rotW, rotH, rotated) = when (rotation) {
        90 -> Triple(rawH, rawW, RectF(rawH - rawBottom, rawLeft, rawH - rawTop, rawRight))
        180 -> Triple(rawW, rawH, RectF(rawW - rawRight, rawH - rawBottom, rawW - rawLeft, rawH - rawTop))
        270 -> Triple(rawH, rawW, RectF(rawTop, rawW - rawRight, rawBottom, rawW - rawLeft))
        else -> Triple(rawW, rawH, RectF(rawLeft, rawTop, rawRight, rawBottom))
    }

    // Step 2: FILL_CENTER scale (cover) — the larger of width/height ratios wins,
    // then we crop the overflow equally on both sides of the longer axis.
    val scale = max(viewW.toFloat() / rotW, viewH.toFloat() / rotH)
    val dispW = rotW * scale
    val dispH = rotH * scale
    val offsetX = (dispW - viewW) / 2f
    val offsetY = (dispH - viewH) / 2f

    return RectF(
        rotated.left * scale - offsetX,
        rotated.top * scale - offsetY,
        rotated.right * scale - offsetX,
        rotated.bottom * scale - offsetY,
    )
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
