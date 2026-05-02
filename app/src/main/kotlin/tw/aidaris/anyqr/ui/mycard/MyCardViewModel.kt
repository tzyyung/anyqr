package tw.aidaris.anyqr.ui.mycard

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.aidaris.anyqr.data.encode.QrEncoder
import tw.aidaris.anyqr.data.encode.VCard
import tw.aidaris.anyqr.data.encode.VCardBuilder
import tw.aidaris.anyqr.data.prefs.MyCardStore
import javax.inject.Inject

data class MyCardUiState(
    val card: VCard = VCard(name = ""),
    val qrBitmap: Bitmap? = null,
    val showFullscreen: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class MyCardViewModel @Inject constructor(
    private val store: MyCardStore,
    private val builder: VCardBuilder,
    private val encoder: QrEncoder,
    @ApplicationContext private val ctx: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(MyCardUiState())
    val state: StateFlow<MyCardUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            store.card.collect { card ->
                _state.value = _state.value.copy(card = card, qrBitmap = generate(card))
            }
        }
    }

    fun onChange(updater: (VCard) -> VCard) {
        _state.value = _state.value.copy(card = updater(_state.value.card))
    }

    fun save() = viewModelScope.launch {
        val card = _state.value.card
        if (card.name.isBlank()) {
            _state.value = _state.value.copy(message = "請至少填入姓名")
            return@launch
        }
        store.save(card)
        _state.value = _state.value.copy(qrBitmap = generate(card), message = "已儲存")
    }

    fun toggleFullscreen() {
        _state.value = _state.value.copy(showFullscreen = !_state.value.showFullscreen)
    }

    fun consumeMessage() { _state.value = _state.value.copy(message = null) }

    fun saveAsPng(uri: Uri, onDone: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val bmp = _state.value.qrBitmap
            if (bmp == null) { onDone(false, "尚未產生 QR"); return@launch }
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                    } ?: error("openOutputStream returned null")
                }
            }
            onDone(ok.isSuccess, ok.exceptionOrNull()?.message)
        }
    }

    private fun generate(card: VCard): Bitmap? {
        if (card.name.isBlank()) return null
        val text = builder.build(card)
        return runCatching { encoder.encodeBitmap(text, 1024) }.getOrNull()
    }
}
