package tw.aidaris.anyqr.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.AnyQrDatabase
import tw.aidaris.anyqr.data.prefs.SettingsStore
import javax.inject.Inject

data class SettingsUiState(val defaultDuplicateWindowSeconds: Int = 300)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val db: AnyQrDatabase,
) : ViewModel() {

    val state: StateFlow<SettingsUiState> = store.defaultDuplicateWindowSeconds
        .let { flow ->
            kotlinx.coroutines.flow.flow {
                flow.collect { emit(SettingsUiState(it)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setDefaultDupWindow(seconds: Int) =
        viewModelScope.launch { store.setDefaultDuplicateWindowSeconds(seconds) }

    fun clearAllData(onDone: () -> Unit) = viewModelScope.launch {
        db.clearAllTables()
        // Re-seed defaults so Tags tab isn't empty afterward.
        // (The actual seed happens via TagRepository if we inject it; here we just clear.)
        onDone()
    }
}
