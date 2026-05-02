package tw.aidaris.anyqr.ui.scanner

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.decode.BarcodeInput
import tw.aidaris.anyqr.data.decode.EInvoiceParser
import tw.aidaris.anyqr.data.decode.ImageScanner
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.duplicate.DuplicateDetector
import tw.aidaris.anyqr.data.files.ScanImageStore
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.INVOICE_TAG_NAME
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class ScannerUiState(
    val tags: List<TagEntity> = emptyList(),
    val pendingScanId: UUID? = null,
    val pendingIsUrl: Boolean = false,
    val pendingUrl: String? = null,
    val activeTagId: UUID? = null,
    val todayCount: Int = 0,
    val lastRawText: String? = null,
    val lastFlashAt: Long = 0L,
    val lastBoxLeft: Float = 0f,
    val lastBoxTop: Float = 0f,
    val lastBoxRight: Float = 0f,
    val lastBoxBottom: Float = 0f,
    val lastBoxValid: Boolean = false,
    val message: String? = null,
    val lastDuplicate: Boolean = false,
    /** Non-null when the user has explicitly entered 發票模式. */
    val invoiceSessionId: String? = null,
    val invoiceSessionScanCount: Int = 0,
)

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val decoder: ScanDecoder,
    private val scanRepo: ScanRepository,
    private val tagRepo: TagRepository,
    private val settings: SettingsStore,
    private val imageStore: ScanImageStore,
    private val imageScanner: ImageScanner,
    private val duplicateDetector: DuplicateDetector,
    private val eInvoiceParser: EInvoiceParser,
) : ViewModel() {

    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    private var lastSameContentMillis = 0L
    private var lastSameContent: String? = null
    private var lastInvoicePairMillis = 0L

    init {
        viewModelScope.launch {
            tagRepo.observeAll().collect { tags ->
                _state.value = _state.value.copy(tags = tags)
            }
        }
        viewModelScope.launch {
            settings.activeTagId.collect { id ->
                _state.value = _state.value.copy(activeTagId = id)
            }
        }
    }

    /** Called by the controller for every frame that decoded any barcodes. */
    fun onBarcodes(detected: List<DetectedBarcode>) {
        if (_state.value.pendingScanId != null) return
        if (detected.isEmpty()) return

        // In an active invoice session, treat each detected barcode as one scan in
        // the session. The session itself groups them — no need for pair-detection.
        if (_state.value.invoiceSessionId != null) {
            // Take one barcode per frame to avoid storms; if there are 2+ unique raws,
            // process all of them since they're part of the same receipt.
            val now = System.currentTimeMillis()
            val cooldown = 800L
            val novel = detected.filter { it.input.rawText != lastSameContent }
            if (novel.isNotEmpty()) {
                lastSameContentMillis = now
                lastSameContent = novel.first().input.rawText
                viewModelScope.launch {
                    novel.forEach { saveScan(it.input, imageUri = null, viewBox = it.viewBox) }
                }
            } else if (now - lastSameContentMillis >= cooldown) {
                lastSameContentMillis = now
                viewModelScope.launch {
                    saveScan(detected.first().input, imageUri = null, viewBox = detected.first().viewBox)
                }
            }
            return
        }

        // Detect e-invoice pair (left + right) in the same frame: save both at once,
        // auto-tag 發票, skip picker.
        val left = detected.firstOrNull {
            eInvoiceParser.parseLeft(it.input.rawText) != null
        }
        val right = detected.firstOrNull {
            it.input.rawText.startsWith("**") &&
                eInvoiceParser.parseRightItems(it.input.rawText).isNotEmpty()
        }
        if (left != null && right != null) {
            val now = System.currentTimeMillis()
            if (now - lastInvoicePairMillis < 8_000L) return
            lastInvoicePairMillis = now
            lastSameContentMillis = now
            lastSameContent = left.input.rawText
            viewModelScope.launch { saveInvoicePair(left, right) }
            return
        }

        // Single-barcode flow: pick the one closest to the image center.
        val target = detected.minBy { d ->
            val box = d.viewBox
            if (box == null) Float.MAX_VALUE
            else {
                val meanX = detected.mapNotNull { it.viewBox?.centerX() }.average().toFloat()
                val meanY = detected.mapNotNull { it.viewBox?.centerY() }.average().toFloat()
                kotlin.math.hypot(box.centerX() - meanX, box.centerY() - meanY)
            }
        }
        onSingleBarcode(target)
    }

    private fun onSingleBarcode(detected: DetectedBarcode) {
        val raw = detected.input.rawText

        if (eInvoiceParser.isEmptyRightQr(raw)) return

        val now = System.currentTimeMillis()
        val cooldown = if (raw == lastSameContent) 8_000L else 800L
        if (now - lastSameContentMillis < cooldown) return
        lastSameContentMillis = now
        lastSameContent = raw

        viewModelScope.launch { saveScan(detected.input, imageUri = null, viewBox = detected.viewBox) }
    }

    fun onPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            uris.forEach { uri ->
                val storedUri = runCatching { imageStore.importImage(uri) }.getOrNull()
                val barcodes = imageScanner.scan(uri)
                if (barcodes.isEmpty()) return@forEach
                barcodes.forEach { input -> saveScan(input, imageUri = storedUri, viewBox = null) }
                successCount++
            }
            if (successCount == 0) {
                _state.value = _state.value.copy(message = "圖片中找不到 QR / barcode")
            }
        }
    }

    fun clearBox() {
        _state.value = _state.value.copy(lastBoxValid = false)
    }

    private suspend fun saveInvoicePair(left: DetectedBarcode, right: DetectedBarcode) {
        val invoiceTag = tagRepo.byName(INVOICE_TAG_NAME)
        val flashAt = System.nanoTime()
        val leftScan = makeScanEntity(left.input, imageUri = null)
        val rightScan = makeScanEntity(right.input, imageUri = null)
        scanRepo.insert(leftScan)
        scanRepo.insert(rightScan)
        if (invoiceTag != null) {
            scanRepo.applyTag(leftScan.id, invoiceTag.id, "AUTO_INVOICE")
            scanRepo.applyTag(rightScan.id, invoiceTag.id, "AUTO_INVOICE")
        }
        val parsed = eInvoiceParser.parseLeft(left.input.rawText)
        val rightCount = eInvoiceParser.parseRightItems(right.input.rawText).size
        val totalItems = (parsed?.items?.size ?: 0) + rightCount
        _state.value = _state.value.copy(
            lastRawText = left.input.rawText,
            todayCount = _state.value.todayCount + 1, // count the receipt as one event
            lastFlashAt = flashAt,
            lastBoxLeft = left.viewBox?.left ?: 0f,
            lastBoxTop = left.viewBox?.top ?: 0f,
            lastBoxRight = left.viewBox?.right ?: 0f,
            lastBoxBottom = left.viewBox?.bottom ?: 0f,
            lastBoxValid = left.viewBox != null,
            message = if (parsed != null)
                "電子發票 ${parsed.invoiceNumber}（NT\$ ${parsed.totalAmountNtd}, $totalItems 項）"
            else "電子發票（合併左右）",
        )
    }

    private suspend fun saveScan(input: BarcodeInput, imageUri: String?, viewBox: android.graphics.RectF?) {
        val scan = makeScanEntity(input, imageUri)
        scanRepo.insert(scan)
        val active = _state.value.activeTagId
        val sessionActive = _state.value.invoiceSessionId != null
        val flashAt = System.nanoTime()
        val urlGuess = guessUrl(scan.rawText)

        val isInvoice = eInvoiceParser.parseLeft(scan.rawText) != null ||
            (scan.rawText.startsWith("**") &&
                eInvoiceParser.parseRightItems(scan.rawText).isNotEmpty())
        val invoiceTag = if (isInvoice || sessionActive) tagRepo.byName(INVOICE_TAG_NAME) else null

        val baseUpdate: (ScannerUiState) -> ScannerUiState = { s ->
            s.copy(
                lastFlashAt = flashAt,
                lastBoxLeft = viewBox?.left ?: 0f,
                lastBoxTop = viewBox?.top ?: 0f,
                lastBoxRight = viewBox?.right ?: 0f,
                lastBoxBottom = viewBox?.bottom ?: 0f,
                lastBoxValid = viewBox != null,
                lastRawText = scan.rawText,
                todayCount = s.todayCount + 1,
                invoiceSessionScanCount = if (sessionActive) s.invoiceSessionScanCount + 1
                else s.invoiceSessionScanCount,
            )
        }
        when {
            sessionActive -> {
                if (invoiceTag != null) scanRepo.applyTag(scan.id, invoiceTag.id, "INVOICE_SESSION")
                _state.value = baseUpdate(_state.value).copy(
                    message = "已加入發票 (#${_state.value.invoiceSessionScanCount + 1})",
                )
            }
            invoiceTag != null -> {
                scanRepo.applyTag(scan.id, invoiceTag.id, "AUTO_INVOICE")
                _state.value = baseUpdate(_state.value).copy(
                    message = "電子發票 (已自動標 發票)",
                )
            }
            active != null -> {
                val isDup = duplicateDetector.isDuplicate(scan.rawText, active)
                scanRepo.applyTag(scan.id, active, "AUTO_ACTIVE")
                _state.value = baseUpdate(_state.value).copy(
                    lastDuplicate = isDup,
                    message = scan.rawText.take(50),
                )
            }
            else -> {
                _state.value = baseUpdate(_state.value).copy(
                    pendingScanId = scan.id,
                    pendingIsUrl = urlGuess != null,
                    pendingUrl = urlGuess,
                )
            }
        }
    }

    private fun makeScanEntity(input: BarcodeInput, imageUri: String?): ScanEntity {
        val parsed = decoder.decode(input)
        return ScanEntity(
            id = UUID.randomUUID(),
            rawText = parsed.rawText,
            format = parsed.format.name,
            parsedType = parsed.parsedType.name,
            parsedData = parsed.parsedDataJson,
            note = null,
            imageUri = imageUri,
            pinned = false,
            createdAt = Instant.now(),
            invoiceSessionId = _state.value.invoiceSessionId,
        )
    }

    private fun guessUrl(text: String): String? {
        val t = text.trim()
        return when {
            t.startsWith("http://", ignoreCase = true) -> t
            t.startsWith("https://", ignoreCase = true) -> t
            t.matches(Regex("""^[\w-]+(\.[\w-]+)+(/.*)?$""")) -> "https://$t"
            else -> null
        }
    }

    fun applyTagToPending(tagId: UUID) {
        val scanId = _state.value.pendingScanId ?: return
        viewModelScope.launch {
            val raw = scanRepo.byId(scanId)?.rawText
            scanRepo.applyTag(scanId, tagId, "PICKER_AT_SCAN")
            val isDup = raw != null && duplicateDetector.isDuplicate(raw, tagId)
            _state.value = _state.value.copy(
                pendingScanId = null,
                pendingIsUrl = false,
                pendingUrl = null,
                lastDuplicate = isDup,
            )
        }
    }

    fun clearDuplicate() {
        _state.value = _state.value.copy(lastDuplicate = false)
    }

    fun setActiveTag(tagId: UUID?) =
        viewModelScope.launch { settings.setActiveTag(tagId) }

    fun dismissPending() {
        _state.value = _state.value.copy(
            pendingScanId = null,
            pendingIsUrl = false,
            pendingUrl = null,
        )
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }

    /** Start a new invoice session. Subsequent scans get the same sessionId. */
    fun startInvoiceSession() {
        _state.value = _state.value.copy(
            invoiceSessionId = UUID.randomUUID().toString(),
            invoiceSessionScanCount = 0,
        )
    }

    /** End the current session: stops grouping, returns to normal scan flow. */
    fun endInvoiceSession() {
        _state.value = _state.value.copy(
            invoiceSessionId = null,
            invoiceSessionScanCount = 0,
        )
    }

    /** Start the next invoice in a row (closes current session, opens a new one). */
    fun nextInvoiceSession() = startInvoiceSession()
}
