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
import tw.aidaris.anyqr.data.decode.ImageScanner
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.duplicate.DuplicateDetector
import tw.aidaris.anyqr.data.files.ScanImageStore
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class ScannerUiState(
    val tags: List<TagEntity> = emptyList(),
    val pendingScanId: UUID? = null,
    val activeTagId: UUID? = null,
    val todayCount: Int = 0,
    val lastRawText: String? = null,
    val lastFlashAt: Long = 0L,        // monotonic; rendered as a quick green flash
    val lastBoxLeft: Float = 0f,
    val lastBoxTop: Float = 0f,
    val lastBoxRight: Float = 0f,
    val lastBoxBottom: Float = 0f,
    val lastBoxValid: Boolean = false,
    val message: String? = null,
    val lastDuplicate: Boolean = false,
)

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val decoder: ScanDecoder,
    private val scanRepo: ScanRepository,
    tagRepo: TagRepository,
    private val settings: SettingsStore,
    private val imageStore: ScanImageStore,
    private val imageScanner: ImageScanner,
    private val duplicateDetector: DuplicateDetector,
) : ViewModel() {

    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    private var lastSameContentMillis = 0L
    private var lastSameContent: String? = null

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

    fun onBarcode(input: BarcodeInput, box: android.graphics.RectF? = null) {
        // Hard gate: while a scan is awaiting tag selection, ignore the camera entirely.
        if (_state.value.pendingScanId != null) return

        val now = System.currentTimeMillis()
        val raw = input.rawText
        // Same-content cooldown: 8 seconds. Different-content debounce: 800 ms.
        val cooldown = if (raw == lastSameContent) 8_000L else 800L
        if (now - lastSameContentMillis < cooldown) return
        lastSameContentMillis = now
        lastSameContent = raw

        viewModelScope.launch { saveScan(input, imageUri = null, box = box) }
    }

    fun clearBox() {
        _state.value = _state.value.copy(lastBoxValid = false)
    }

    fun onPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            uris.forEach { uri ->
                val storedUri = runCatching { imageStore.importImage(uri) }.getOrNull()
                val barcodes = imageScanner.scan(uri)
                if (barcodes.isEmpty()) return@forEach
                barcodes.forEach { input -> saveScan(input, imageUri = storedUri, box = null) }
                successCount++
            }
            if (successCount == 0) {
                _state.value = _state.value.copy(message = "圖片中找不到 QR / barcode")
            }
        }
    }

    private suspend fun saveScan(input: BarcodeInput, imageUri: String?, box: android.graphics.RectF?) {
        val parsed = decoder.decode(input)
        val scan = ScanEntity(
            id = UUID.randomUUID(),
            rawText = parsed.rawText,
            format = parsed.format.name,
            parsedType = parsed.parsedType.name,
            parsedData = parsed.parsedDataJson,
            note = null,
            imageUri = imageUri,
            pinned = false,
            createdAt = Instant.now(),
        )
        scanRepo.insert(scan)
        val active = _state.value.activeTagId
        val flashAt = System.nanoTime()
        val boxValid = box != null
        if (active != null) {
            val isDup = duplicateDetector.isDuplicate(parsed.rawText, active)
            scanRepo.applyTag(scan.id, active, "AUTO_ACTIVE")
            _state.value = _state.value.copy(
                lastRawText = parsed.rawText,
                todayCount = _state.value.todayCount + 1,
                lastFlashAt = flashAt,
                lastBoxLeft = box?.left ?: 0f,
                lastBoxTop = box?.top ?: 0f,
                lastBoxRight = box?.right ?: 0f,
                lastBoxBottom = box?.bottom ?: 0f,
                lastBoxValid = boxValid,
                lastDuplicate = isDup,
                message = parsed.rawText.take(50),
            )
        } else {
            _state.value = _state.value.copy(
                pendingScanId = scan.id,
                lastRawText = parsed.rawText,
                todayCount = _state.value.todayCount + 1,
                lastFlashAt = flashAt,
                lastBoxLeft = box?.left ?: 0f,
                lastBoxTop = box?.top ?: 0f,
                lastBoxRight = box?.right ?: 0f,
                lastBoxBottom = box?.bottom ?: 0f,
                lastBoxValid = boxValid,
            )
        }
    }

    fun applyTagToPending(tagId: UUID) {
        val scanId = _state.value.pendingScanId ?: return
        viewModelScope.launch {
            val raw = scanRepo.byId(scanId)?.rawText
            scanRepo.applyTag(scanId, tagId, "PICKER_AT_SCAN")
            val isDup = raw != null && duplicateDetector.isDuplicate(raw, tagId)
            _state.value = _state.value.copy(pendingScanId = null, lastDuplicate = isDup)
        }
    }

    fun clearDuplicate() {
        _state.value = _state.value.copy(lastDuplicate = false)
    }

    fun setActiveTag(tagId: UUID?) =
        viewModelScope.launch { settings.setActiveTag(tagId) }

    fun dismissPending() {
        _state.value = _state.value.copy(pendingScanId = null)
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }
}
