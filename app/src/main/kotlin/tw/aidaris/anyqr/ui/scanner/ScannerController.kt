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

                // ML Kit returns boxes already rotated to upright orientation.
                val rotated = rotation == 90 || rotation == 270
                val uprightW = if (rotated) rawH else rawW
                val uprightH = if (rotated) rawW else rawH
                val cx = uprightW / 2f
                val cy = uprightH / 2f
                val target = candidates.minBy { b ->
                    val box = b.boundingBox
                    if (box == null) Float.MAX_VALUE
                    else hypot(box.exactCenterX() - cx, box.exactCenterY() - cy)
                }

                val viewBox = target.boundingBox?.let { box ->
                    val pv = previewView
                    if (pv == null || pv.width == 0 || pv.height == 0) null
                    else {
                        val mapped = mapImageBoxToView(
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
                        android.util.Log.d(
                            "anyqr.box",
                            "raw=${box} rawDims=${rawW}x${rawH} rot=$rotation " +
                                "view=${pv.width}x${pv.height} -> mapped=$mapped"
                        )
                        mapped
                    }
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
 * Map a bounding box from ML Kit's rotated-upright image coordinates to PreviewView pixel
 * coordinates. ML Kit already rotates the box to be relative to the upright orientation
 * (per InputImage.fromMediaImage docs), so the only thing left is FILL_CENTER scale+crop.
 *
 * `rawW`/`rawH` are the raw ImageProxy dimensions (sensor frame). After rotation the
 * "upright" image dimensions swap when rotation is 90/270.
 *
 * Back camera only — no horizontal mirror.
 */
internal fun mapImageBoxToView(
    rawLeft: Float, rawTop: Float, rawRight: Float, rawBottom: Float,
    rawW: Int, rawH: Int,
    rotation: Int,
    viewW: Int, viewH: Int,
): RectF {
    val rotated = rotation == 90 || rotation == 270
    val uprightW = if (rotated) rawH else rawW
    val uprightH = if (rotated) rawW else rawH

    val scale = max(viewW.toFloat() / uprightW, viewH.toFloat() / uprightH)
    val dispW = uprightW * scale
    val dispH = uprightH * scale
    val offsetX = (dispW - viewW) / 2f
    val offsetY = (dispH - viewH) / 2f

    return RectF(
        rawLeft * scale - offsetX,
        rawTop * scale - offsetY,
        rawRight * scale - offsetX,
        rawBottom * scale - offsetY,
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
