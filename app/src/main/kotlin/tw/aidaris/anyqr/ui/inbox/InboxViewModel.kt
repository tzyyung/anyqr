package tw.aidaris.anyqr.ui.inbox

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.ScanTagDao
import tw.aidaris.anyqr.data.db.TagDao
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.export.CsvExporter
import tw.aidaris.anyqr.data.export.ExportRow
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

data class InboxRow(val scan: ScanEntity, val tags: List<TagEntity>)
data class DateSection(val label: String, val rows: List<InboxRow>)
data class InboxUiState(
    val sections: List<DateSection> = emptyList(),
    val selectedIds: Set<UUID> = emptySet(),
    val message: String? = null,
)

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val scanRepo: ScanRepository,
    private val scanTagDao: ScanTagDao,
    private val tagDao: TagDao,
    private val exporter: CsvExporter,
    @ApplicationContext private val ctx: Context,
) : ViewModel() {

    private val selected = MutableStateFlow<Set<UUID>>(emptySet())

    val state: StateFlow<InboxUiState> = combine(
        scanRepo.observeAll(),
        scanTagDao.observeAll(),
        tagDao.observeAll(),
        selected,
    ) { scans, links, tags, sel ->
        val tagById = tags.associateBy { it.id }
        val tagsByScan: Map<UUID, List<TagEntity>> =
            links.groupBy { it.scanId }
                .mapValues { (_, list) -> list.mapNotNull { tagById[it.tagId] } }
        InboxUiState(
            sections = groupByDay(scans, tagsByScan),
            selectedIds = sel,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    fun toggleSelection(id: UUID) {
        selected.value = selected.value.let { cur ->
            if (cur.contains(id)) cur - id else cur + id
        }
    }

    fun clearSelection() { selected.value = emptySet() }

    fun deleteSelected() = viewModelScope.launch {
        selected.value.forEach { scanRepo.delete(it) }
        selected.value = emptySet()
    }

    fun updateNote(id: UUID, note: String?) =
        viewModelScope.launch { scanRepo.updateNote(id, note) }

    fun delete(id: UUID) = viewModelScope.launch { scanRepo.delete(id) }

    fun setPinned(id: UUID, pinned: Boolean) =
        viewModelScope.launch { scanRepo.setPinned(id, pinned) }

    fun exportAllTo(uri: Uri, onDone: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching {
                val scans = scanRepo.observeAll().first()
                val links = scanTagDao.observeAll().first()
                val tags = tagDao.observeAll().first()
                val tagById = tags.associateBy { it.id }
                val rows = scans.map { s ->
                    val names = links.filter { it.scanId == s.id }
                        .mapNotNull { tagById[it.tagId]?.name }
                    ExportRow(s, names)
                }
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { exporter.writeTo(rows, it) }
                        ?: error("openOutputStream returned null")
                }
            }
            onDone(ok.isSuccess, ok.exceptionOrNull()?.message)
        }
    }

    private fun groupByDay(
        scans: List<ScanEntity>,
        tagsByScan: Map<UUID, List<TagEntity>>,
    ): List<DateSection> {
        val today = LocalDate.now()
        return scans.groupBy { LocalDate.ofInstant(it.createdAt, ZoneId.systemDefault()) }
            .toSortedMap(compareByDescending { it })
            .map { (day, items) ->
                val label = when (day) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> "%d/%d".format(day.monthValue, day.dayOfMonth)
                }
                DateSection(label, items.map { InboxRow(it, tagsByScan[it.id].orEmpty()) })
            }
    }
}
