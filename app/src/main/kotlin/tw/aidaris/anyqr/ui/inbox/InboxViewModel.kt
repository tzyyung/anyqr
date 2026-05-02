package tw.aidaris.anyqr.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

data class InboxRow(val scan: ScanEntity)
data class DateSection(val label: String, val rows: List<InboxRow>)
data class InboxUiState(val sections: List<DateSection> = emptyList())

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val scanRepo: ScanRepository,
) : ViewModel() {
    val state: StateFlow<InboxUiState> = scanRepo.observeAll()
        .map { InboxUiState(groupByDay(it)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    fun updateNote(id: UUID, note: String?) = viewModelScope.launch {
        scanRepo.updateNote(id, note)
    }

    fun delete(id: UUID) = viewModelScope.launch { scanRepo.delete(id) }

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
