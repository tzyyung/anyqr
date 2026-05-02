package tw.aidaris.anyqr.ui.scanner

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
import tw.aidaris.anyqr.data.decode.ScanDecoder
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
)

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val decoder: ScanDecoder,
    private val scanRepo: ScanRepository,
    tagRepo: TagRepository,
    private val settings: SettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    private var lastInsertMillis = 0L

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

    fun onBarcode(input: BarcodeInput) {
        val now = System.currentTimeMillis()
        if (now - lastInsertMillis < 1500) return
        lastInsertMillis = now
        viewModelScope.launch {
            val parsed = decoder.decode(input)
            val scan = ScanEntity(
                id = UUID.randomUUID(),
                rawText = parsed.rawText,
                format = parsed.format.name,
                parsedType = parsed.parsedType.name,
                parsedData = parsed.parsedDataJson,
                note = null, imageUri = null, pinned = false,
                createdAt = Instant.now(),
            )
            scanRepo.insert(scan)
            val active = _state.value.activeTagId
            if (active != null) {
                scanRepo.applyTag(scan.id, active, "AUTO_ACTIVE")
                _state.value = _state.value.copy(
                    lastRawText = parsed.rawText,
                    todayCount = _state.value.todayCount + 1,
                )
            } else {
                _state.value = _state.value.copy(
                    pendingScanId = scan.id,
                    lastRawText = parsed.rawText,
                    todayCount = _state.value.todayCount + 1,
                )
            }
        }
    }

    fun applyTagToPending(tagId: UUID) {
        val scanId = _state.value.pendingScanId ?: return
        viewModelScope.launch {
            scanRepo.applyTag(scanId, tagId, "PICKER_AT_SCAN")
            _state.value = _state.value.copy(pendingScanId = null)
        }
    }

    fun setActiveTag(tagId: UUID?) =
        viewModelScope.launch { settings.setActiveTag(tagId) }

    fun dismissPending() {
        _state.value = _state.value.copy(pendingScanId = null)
    }
}
