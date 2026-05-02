package tw.aidaris.anyqr.ui.showqr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.encode.QrEncoder
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.util.UUID
import javax.inject.Inject

enum class DisplayMode { REGENERATED, ORIGINAL }

data class ShowQrUiState(
    val scan: ScanEntity? = null,
    val regenerated: Bitmap? = null,
    val original: Bitmap? = null,
    val mode: DisplayMode = DisplayMode.REGENERATED,
    val errorMessage: String? = null,
)

@HiltViewModel
class ShowQrViewModel @Inject constructor(
    private val scanRepo: ScanRepository,
    private val encoder: QrEncoder,
) : ViewModel() {

    private val _state = MutableStateFlow(ShowQrUiState())
    val state: StateFlow<ShowQrUiState> = _state.asStateFlow()

    fun load(scanId: UUID) {
        viewModelScope.launch {
            val scan = scanRepo.byId(scanId)
            if (scan == null) {
                _state.value = _state.value.copy(errorMessage = "找不到此筆掃描")
                return@launch
            }
            val regen = withContext(Dispatchers.IO) {
                runCatching { encoder.encodeBitmap(scan.rawText, 768) }.getOrNull()
            }
            val original = scan.imageUri?.let { uri ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        BitmapFactory.decodeFile(Uri.parse(uri).path!!)
                    }.getOrNull()
                }
            }
            val mode = if (regen != null) DisplayMode.REGENERATED else DisplayMode.ORIGINAL
            _state.value = ShowQrUiState(
                scan = scan,
                regenerated = regen,
                original = original,
                mode = mode,
                errorMessage = if (regen == null && original == null)
                    "無法重新顯示，沒有原圖可用"
                else null,
            )
        }
    }

    fun toggleMode() {
        val s = _state.value
        val next = when (s.mode) {
            DisplayMode.REGENERATED -> if (s.original != null) DisplayMode.ORIGINAL else s.mode
            DisplayMode.ORIGINAL -> if (s.regenerated != null) DisplayMode.REGENERATED else s.mode
        }
        _state.value = s.copy(mode = next)
    }
}
