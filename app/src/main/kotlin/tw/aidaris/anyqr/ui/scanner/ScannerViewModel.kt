package tw.aidaris.anyqr.ui.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.decode.BarcodeInput
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class ScannerUiState(
    val lastRawText: String? = null,
    val todayCount: Int = 0,
)

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val decoder: ScanDecoder,
    private val scanRepo: ScanRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    private var lastInsertMillis = 0L

    fun onBarcode(input: BarcodeInput) {
        val now = System.currentTimeMillis()
        if (now - lastInsertMillis < 1500) return  // debounce continuous scans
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
            _state.value = _state.value.copy(
                lastRawText = parsed.rawText,
                todayCount = _state.value.todayCount + 1,
            )
        }
    }
}
