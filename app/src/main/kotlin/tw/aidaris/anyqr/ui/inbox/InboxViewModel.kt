package tw.aidaris.anyqr.ui.inbox

import android.content.Context
import android.net.Uri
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
import tw.aidaris.anyqr.data.db.ScanTagDao
import tw.aidaris.anyqr.data.db.TagDao
import tw.aidaris.anyqr.data.export.CsvExporter
import tw.aidaris.anyqr.data.export.ExportRow
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

data class InboxRow(val scan: ScanEntity)
data class DateSection(val label: String, val rows: List<InboxRow>)
data class InboxUiState(
    val sections: List<DateSection> = emptyList(),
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

    val state: StateFlow<InboxUiState> = scanRepo.observeAll()
        .map { InboxUiState(groupByDay(it)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    fun updateNote(id: UUID, note: String?) =
        viewModelScope.launch { scanRepo.updateNote(id, note) }

    fun delete(id: UUID) = viewModelScope.launch { scanRepo.delete(id) }

    fun setPinned(id: UUID, pinned: Boolean) =
        viewModelScope.launch { scanRepo.setPinned(id, pinned) }

    /** Writes all current scans (with their tag names) to the SAF URI. */
    fun exportAllTo(uri: Uri, onDone: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching {
                val scans = scanRepo.observeAll().first()
                val scanIdToTagIds = scans.associate { s ->
                    s.id to scanTagDao.tagIdsForScans(listOf(s.id))
                }
                val tagIdToName = tagDao.observeAll().first().associate { it.id to it.name }
                val rows = scans.map { s ->
                    ExportRow(s, (scanIdToTagIds[s.id] ?: emptyList()).mapNotNull { tagIdToName[it] })
                }
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { exporter.writeTo(rows, it) }
                        ?: error("openOutputStream returned null")
                }
            }
            onDone(ok.isSuccess, ok.exceptionOrNull()?.message)
        }
    }

    private fun groupByDay(scans: List<ScanEntity>): List<DateSection> {
        val today = LocalDate.now()
        return scans.groupBy { LocalDate.ofInstant(it.createdAt, ZoneId.systemDefault()) }
            .toSortedMap(compareByDescending { it })
            .map { (day, items) ->
                val label = when (day) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> "%d/%d".format(day.monthValue, day.dayOfMonth)
                }
                DateSection(label, items.map(::InboxRow))
            }
    }
}
