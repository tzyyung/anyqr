package tw.aidaris.anyqr.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.aidaris.anyqr.data.db.AnyQrDatabase
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.TagRepository
import javax.inject.Inject

data class SettingsUiState(
    val defaultDuplicateWindowSeconds: Int = 300,
    val hapticOnComplete: Boolean = false,
    val soundOnComplete: Boolean = false,
    val postBatchCooldownSeconds: Int = 2,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val db: AnyQrDatabase,
    private val tagRepo: TagRepository,
) : ViewModel() {

    val state: StateFlow<SettingsUiState> = kotlinx.coroutines.flow.combine(
        store.defaultDuplicateWindowSeconds,
        store.hapticOnCompleteFlow,
        store.soundOnCompleteFlow,
        store.postBatchCooldownSecondsFlow,
    ) { dup, haptic, sound, cooldown ->
        SettingsUiState(dup, haptic, sound, cooldown)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setDefaultDupWindow(seconds: Int) =
        viewModelScope.launch { store.setDefaultDuplicateWindowSeconds(seconds) }

    fun setHaptic(enabled: Boolean) =
        viewModelScope.launch { store.setHapticOnComplete(enabled) }

    fun setSound(enabled: Boolean) =
        viewModelScope.launch { store.setSoundOnComplete(enabled) }

    fun setPostBatchCooldown(seconds: Int) =
        viewModelScope.launch { store.setPostBatchCooldownSeconds(seconds) }

    fun clearAllData(onDone: () -> Unit) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            db.clearAllTables()
            // Re-seed defaults so Tags tab isn't empty afterward.
            tagRepo.seedDefaultsIfEmpty()
        }
        onDone()
    }
}
