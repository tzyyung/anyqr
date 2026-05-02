package tw.aidaris.anyqr.ui.scanner

import android.annotation.SuppressLint
import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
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

class ScannerController(private val onBarcode: (BarcodeInput) -> Unit) {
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
                    ia.setAnalyzer(executor) { proxy ->
                        val media = proxy.image
                        if (media != null) {
                            val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                            scanner.process(img)
                                .addOnSuccessListener { barcodes ->
                                    barcodes.firstOrNull { !it.rawValue.isNullOrEmpty() }?.let { b ->
                                        onBarcode(b.toInput())
                                    }
                                }
                                .addOnCompleteListener { proxy.close() }
                        } else {
                            proxy.close()
                        }
                    }
                }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(ctx))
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
