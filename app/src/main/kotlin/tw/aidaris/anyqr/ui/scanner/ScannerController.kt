package tw.aidaris.anyqr.ui.scanner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RectF
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.TimeUnit
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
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

/**
 * One paper-invoice candidate extracted from camera OCR: 字軌+8位 number,
 * plus the lottery period code (民國年期別, e.g. "11406") if the surrounding
 * text mentioned it.
 */
data class PaperInvoiceMatch(val number: String, val periodCode: String?)

class ScannerController(
    /** All decoded barcodes from a single frame; never empty when called. */
    private val onBarcodes: (List<DetectedBarcode>) -> Unit,
    /**
     * Called for each OCR frame that yielded either a 字軌+8位 invoice number,
     * a 民國X年Y-Z月 period phrase, or both. [framePeriodCode] may carry a period
     * even when [matches] is empty (so a follow-up scan focused on the date row
     * can still update an in-progress batch).
     * Called at most once per ~700 ms while OCR mode is active.
     */
    private val onPaperInvoices: (matches: List<PaperInvoiceMatch>, framePeriodCode: String?) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    // Restrict the ML Kit decoder to formats this app actually handles — per
    // ML Kit docs, narrowing the format list improves both detection latency
    // and accuracy. CODE_39 (Taiwan e-invoice barcode) was being missed at
    // close range with the unrestricted decoder.
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_93,
                Barcode.FORMAT_CODABAR,
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_ITF,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_PDF417,
                Barcode.FORMAT_DATA_MATRIX,
                Barcode.FORMAT_AZTEC,
            )
            .build()
    )
    // Chinese model also recognises latin/digits, so 字軌+8位 still parses.
    private val textRecognizer =
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private var previewView: PreviewView? = null
    private var camera: Camera? = null
    @Volatile private var ocrMode: Boolean = false
    private var lastOcrAtNanos: Long = 0L
    @Volatile private var pendingOneShotOcr: ((String) -> Unit)? = null

    /** Request that the next ImageAnalysis frame be OCR'd (instead of barcode-scanned).
     *  [onResult] receives the recognized text. Used to grab a single seller-name
     *  candidate after an e-invoice scan without flipping into OCR mode. */
    fun requestOneShotOcr(onResult: (String) -> Unit) {
        pendingOneShotOcr = onResult
    }
    private val invoiceNumberPattern = Regex("""\b([A-Z]{2})[\s\-]?(\d{8})\b""")
    // Year must be exactly 3 digits — current ROC year is 115; "15" or "23" type
    // 2-digit OCR misreads previously got accepted and produced bogus periods.
    private val periodPattern = Regex(
        """(?:中華民國|民國)?\s*(\d{3})\s*年\s*(\d{1,2})\s*[-－—~～至]\s*(\d{1,2})\s*月"""
    )

    fun setOcrMode(enabled: Boolean) {
        ocrMode = enabled
        // Auto-zoom in OCR mode so small print is more legible to ML Kit.
        runCatching {
            camera?.cameraControl?.setZoomRatio(if (enabled) 2.0f else 1.0f)
        }
    }

    /** Set zoom, clamped to camera-reported bounds. Returns the actual applied ratio. */
    fun setZoom(ratio: Float): Float {
        val cam = camera ?: return ratio
        val zs = cam.cameraInfo.zoomState.value
        val target = if (zs != null) ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio) else ratio
        runCatching { cam.cameraControl.setZoomRatio(target) }
        return target
    }

    /** Camera-reported zoom range, or null if camera isn't bound yet. */
    fun zoomRange(): Pair<Float, Float>? {
        val zs = camera?.cameraInfo?.zoomState?.value ?: return null
        return zs.minZoomRatio to zs.maxZoomRatio
    }

    fun setTorch(enabled: Boolean) {
        runCatching { camera?.cameraControl?.enableTorch(enabled) }
    }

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
                // Slim 1D barcodes (e.g. Taiwan e-invoice CODE_39) need pixel
                // density to decode reliably. 1280×720 was missing barcodes
                // sitting next to the QR pair on a typical receipt held at
                // arm's length; 1920×1080 reads them while still being light
                // enough for live analysis.
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1920, 1080),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            )
                        )
                        .build()
                )
                .build().also { ia ->
                    ia.setAnalyzer(executor) { proxy -> onAnalyze(proxy) }
                }
            provider.unbindAll()
            camera = provider.bindToLifecycle(
                owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis,
            )
        }, ContextCompat.getMainExecutor(ctx))
    }

    /** Tap-to-focus at a PreviewView pixel coordinate. */
    fun focusAt(viewX: Float, viewY: Float) {
        val pv = previewView
        val cam = camera
        if (pv == null || cam == null) {
            android.util.Log.w("anyqr.focus", "focusAt skipped: pv=$pv cam=$cam")
            return
        }
        val factory = pv.meteringPointFactory
        val point = factory.createPoint(viewX, viewY)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        try {
            val future = cam.cameraControl.startFocusAndMetering(action)
            future.addListener({
                runCatching {
                    val result = future.get()
                    android.util.Log.d(
                        "anyqr.focus",
                        "focus at ($viewX, $viewY) success=${result.isFocusSuccessful}"
                    )
                }.onFailure {
                    android.util.Log.w("anyqr.focus", "focus future failed", it)
                }
            }, ContextCompat.getMainExecutor(pv.context))
        } catch (t: Throwable) {
            android.util.Log.w("anyqr.focus", "focus call threw", t)
        }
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

        // One-shot OCR request (e.g. seller-name lookup after e-invoice scan).
        // Skip a single barcode frame to read text instead.
        val oneShot = pendingOneShotOcr
        if (oneShot != null && !ocrMode) {
            pendingOneShotOcr = null
            textRecognizer.process(img)
                .addOnSuccessListener { result -> oneShot(result.text) }
                .addOnFailureListener { oneShot("") }
                .addOnCompleteListener { proxy.close() }
            return
        }

        if (ocrMode) {
            // Throttle OCR to ~one call per 700ms; full text recognition is heavy.
            val now = System.nanoTime()
            if (now - lastOcrAtNanos < 700_000_000L) {
                proxy.close()
                return
            }
            lastOcrAtNanos = now
            textRecognizer.process(img)
                .addOnSuccessListener { result ->
                    val text = result.text
                    val periodCode = periodPattern.find(text)?.let { m ->
                        val rocYear = m.groupValues[1].toIntOrNull()
                        val startMonth = m.groupValues[2].toIntOrNull()
                        val endMonth = m.groupValues[3].toIntOrNull()
                        val nowRoc = java.time.LocalDate.now().year - 1911
                        when {
                            rocYear == null || startMonth == null || endMonth == null -> null
                            // Within ~3 years of today; rejects "民國 15 年" type misreads.
                            rocYear !in (nowRoc - 3)..(nowRoc + 1) -> null
                            startMonth !in 1..12 -> null
                            // Periods are bimonthly: end month should be start+1 (e.g. 11-12月).
                            endMonth != startMonth + 1 -> null
                            else -> "%03d%02d".format(rocYear, (startMonth + 1) / 2)
                        }
                    }
                    val matches = invoiceNumberPattern.findAll(text)
                        .map {
                            PaperInvoiceMatch(
                                number = it.groupValues[1] + it.groupValues[2],
                                periodCode = periodCode,
                            )
                        }
                        .distinctBy { it.number }
                        .toList()
                    if (matches.isNotEmpty() || periodCode != null) {
                        onPaperInvoices(matches, periodCode)
                    }
                }
                .addOnCompleteListener { proxy.close() }
            return
        }

        scanner.process(img)
            .addOnSuccessListener { barcodes ->
                if (barcodes.isNotEmpty()) {
                    android.util.Log.d(
                        "anyqr.decode",
                        "decoded ${barcodes.size}: " + barcodes.joinToString(",") {
                            "fmt=${it.format} raw='${it.rawValue?.take(30)}' bytes=${it.rawBytes?.size ?: 0}"
                        }
                    )
                }
                // Some Taiwan e-invoice POS encode the right QR with 編碼方式=0
                // (Big5) per 財政部 spec. ML Kit's default UTF-8 decode returns
                // null rawValue for those. Fall back to Big5 on the raw bytes
                // so we can still ingest. If both UTF-8 and Big5 fail, drop.
                val candidates = barcodes.mapNotNull { b ->
                    b.rawValue?.takeIf { it.isNotEmpty() }?.let { return@mapNotNull b to it }
                    val raw = b.rawBytes ?: return@mapNotNull null
                    if (raw.isEmpty()) return@mapNotNull null
                    val text = runCatching { raw.toString(charset("Big5")) }.getOrNull()
                    if (text.isNullOrEmpty()) null else b to text
                }
                if (candidates.isEmpty()) return@addOnSuccessListener

                val pv = previewView
                val results = candidates.map { (b, text) ->
                    val viewBox = b.boundingBox?.let { box ->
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
                    DetectedBarcode(b.toInput(text), viewBox)
                }
                onBarcodes(results)
            }
            .addOnCompleteListener { proxy.close() }
    }

    fun close() {
        camera = null
        previewView = null
        executor.shutdown()
        scanner.close()
        textRecognizer.close()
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

internal fun Barcode.toInput(rawTextOverride: String? = null): BarcodeInput {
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
        rawText = rawTextOverride ?: rawValue ?: "",
        format = format,
        valueType = valueType,
        structured = structured,
    )
}
