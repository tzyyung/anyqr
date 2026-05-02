package tw.aidaris.anyqr.ui.tags

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.export.CsvExporter
import tw.aidaris.anyqr.data.export.ExportRow
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.util.UUID
import javax.inject.Inject

data class TagDetailUiState(
    val tag: TagEntity? = null,
    val pinned: List<ScanEntity> = emptyList(),
    val recent: List<ScanEntity> = emptyList(),
)

@HiltViewModel
class TagDetailViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val tagRepo: TagRepository,
    private val scanRepo: ScanRepository,
    private val settings: SettingsStore,
    private val exporter: CsvExporter,
    @ApplicationContext private val ctx: Context,
) : ViewModel() {

    private val tagId: UUID = UUID.fromString(saved.get<String>("tagId")!!)

    val state: StateFlow<TagDetailUiState> = scanRepo.observeByTag(tagId)
        .map { all ->
            TagDetailUiState(
                tag = tagRepo.byId(tagId),
                pinned = all.filter { it.pinned },
                recent = all.filterNot { it.pinned },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagDetailUiState())

    fun setActive() = viewModelScope.launch { settings.setActiveTag(tagId) }

    fun rename(name: String) = viewModelScope.launch { tagRepo.rename(tagId, name) }
    fun setNoteTemplate(template: String?) =
        viewModelScope.launch { tagRepo.setNoteTemplate(tagId, template) }
    fun setDuplicateWindow(seconds: Int) =
        viewModelScope.launch { tagRepo.setDuplicateWindow(tagId, seconds) }
    fun delete() = viewModelScope.launch { tagRepo.delete(tagId) }

    fun setPinned(scanId: UUID, pinned: Boolean) =
        viewModelScope.launch { scanRepo.setPinned(scanId, pinned) }

    fun exportTo(uri: Uri, onDone: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching {
                val tag = tagRepo.byId(tagId) ?: error("tag not found")
                val scans = scanRepo.observeByTag(tagId).first()
                val rows = scans.map { ExportRow(it, listOf(tag.name)) }
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { exporter.writeTo(rows, it) }
                        ?: error("openOutputStream returned null")
                }
            }
            onDone(ok.isSuccess, ok.exceptionOrNull()?.message)
        }
    }
}
