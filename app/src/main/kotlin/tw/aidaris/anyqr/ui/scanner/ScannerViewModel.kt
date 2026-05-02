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
import tw.aidaris.anyqr.data.files.ScanImageStore
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class ScannerUiState(
    val tags: List<TagEntity> = emptyList(),
    /** Scans waiting to be batched + tagged via a chip tap. Empty = no batch in progress. */
    val pendingScanIds: List<UUID> = emptyList(),
    val pendingCount: Int = 0,
    /**
     * `true` when the user pressed [+繼續累積] — camera unblocked, more scans
     * append to the current batch silently. Reset to `false` whenever a new scan
     * arrives (so chips reappear) or the batch is closed.
     */
    val accumulating: Boolean = false,
    val todayCount: Int = 0,
    val lastRawText: String? = null,
    val lastFlashAt: Long = 0L,
    val lastBoxLeft: Float = 0f,
    val lastBoxTop: Float = 0f,
    val lastBoxRight: Float = 0f,
    val lastBoxBottom: Float = 0f,
    val lastBoxValid: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val decoder: ScanDecoder,
    private val scanRepo: ScanRepository,
    tagRepo: TagRepository,
    private val imageStore: ScanImageStore,
    private val imageScanner: ImageScanner,
    private val eInvoiceParser: EInvoiceParser,
) : ViewModel() {

    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    /** Raw texts already in the current pending batch — dedupe per batch. */
    private val pendingSeenRaws = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            tagRepo.observeAll().collect { tags ->
                _state.value = _state.value.copy(tags = tags)
            }
        }
    }

    /** Called by the controller for every frame that decoded any barcodes. */
    fun onBarcodes(detected: List<DetectedBarcode>) {
        if (detected.isEmpty()) return

        // While chips are visible (not accumulating) and we already have a pending
        // scan, ignore further detections — user must respond first.
        if (!_state.value.accumulating && _state.value.pendingScanIds.isNotEmpty()) return

        // Pick one barcode per frame: closest-to-center heuristic from earlier.
        val target = detected.minBy { d ->
            val box = d.viewBox
            if (box == null) Float.MAX_VALUE
            else {
                val meanX = detected.mapNotNull { it.viewBox?.centerX() }.average().toFloat()
                val meanY = detected.mapNotNull { it.viewBox?.centerY() }.average().toFloat()
                kotlin.math.hypot(box.centerX() - meanX, box.centerY() - meanY)
            }
        }
        ingest(target)
    }

    private fun ingest(detected: DetectedBarcode) {
        val raw = detected.input.rawText
        if (eInvoiceParser.isEmptyRightQr(raw)) return
        if (raw in pendingSeenRaws) return  // dedupe within batch

        pendingSeenRaws += raw
        viewModelScope.launch {
            val scan = makeScanEntity(detected.input, imageUri = null)
            scanRepo.insert(scan)
            val flashAt = System.nanoTime()
            val viewBox = detected.viewBox
            _state.value = _state.value.copy(
                pendingScanIds = _state.value.pendingScanIds + scan.id,
                pendingCount = _state.value.pendingCount + 1,
                accumulating = false,            // any new scan re-blocks until user responds
                lastRawText = raw,
                lastFlashAt = flashAt,
                lastBoxLeft = viewBox?.left ?: 0f,
                lastBoxTop = viewBox?.top ?: 0f,
                lastBoxRight = viewBox?.right ?: 0f,
                lastBoxBottom = viewBox?.bottom ?: 0f,
                lastBoxValid = viewBox != null,
                todayCount = _state.value.todayCount + 1,
            )
        }
    }

    fun onPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            uris.forEach { uri ->
                val storedUri = runCatching { imageStore.importImage(uri) }.getOrNull()
                val barcodes = imageScanner.scan(uri)
                if (barcodes.isEmpty()) return@forEach
                barcodes.forEach { input ->
                    val scan = makeScanEntity(input, imageUri = storedUri)
                    scanRepo.insert(scan)
                    pendingSeenRaws += scan.rawText
                    _state.value = _state.value.copy(
                        pendingScanIds = _state.value.pendingScanIds + scan.id,
                        pendingCount = _state.value.pendingCount + 1,
                        accumulating = false,
                        lastRawText = scan.rawText,
                        todayCount = _state.value.todayCount + 1,
                    )
                }
                successCount++
            }
            if (successCount == 0) {
                _state.value = _state.value.copy(message = "圖片中找不到 QR / barcode")
            }
        }
    }

    /** User picked a tag chip → save the entire pending batch with that tag. */
    fun applyTagToBatch(tagId: UUID) {
        finishBatch(tagId, "PICKER_AT_SCAN")
    }

    /** User pressed 「略過」→ save batch with sessionId only, no tag. */
    fun skipBatch() {
        finishBatch(tagId = null, via = "SKIP")
    }

    private fun finishBatch(tagId: UUID?, via: String) {
        val scanIds = _state.value.pendingScanIds
        if (scanIds.isEmpty()) return
        val sessionId = UUID.randomUUID().toString()
        viewModelScope.launch {
            scanRepo.applySessionAndTag(scanIds, sessionId, tagId, via)
        }
        pendingSeenRaws.clear()
        _state.value = _state.value.copy(
            pendingScanIds = emptyList(),
            pendingCount = 0,
            accumulating = false,
        )
    }

    /** User pressed 「+繼續累積」→ unblock camera, hide chips until next scan. */
    fun continueAccumulating() {
        if (_state.value.pendingScanIds.isEmpty()) return
        _state.value = _state.value.copy(accumulating = true)
    }

    /**
     * Called when the scanner screen is leaving (user navigates away).
     * If a batch is pending, auto-skip so scans aren't stranded without sessionId.
     */
    fun onLeaveScreen() {
        if (_state.value.pendingScanIds.isNotEmpty()) {
            finishBatch(tagId = null, via = "AUTO_SKIP_ON_LEAVE")
        }
    }

    fun clearBox() {
        _state.value = _state.value.copy(lastBoxValid = false)
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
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
            sessionId = null,    // assigned at finishBatch
        )
    }
}
