package tw.aidaris.anyqr.ui.tags

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.TagDao
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.repo.TagRepository
import java.util.UUID
import javax.inject.Inject

data class TagRow(val tag: TagEntity, val scanCount: Int)
data class TagsUiState(val tags: List<TagRow> = emptyList())

@HiltViewModel
class TagsViewModel @Inject constructor(
    private val repo: TagRepository,
    tagDao: TagDao,
) : ViewModel() {

    val state: StateFlow<TagsUiState> =
        combine(repo.observeAll(), tagDao.observeScanCounts()) { tags, counts ->
            val countMap = counts.associate { it.tagId to it.scanCount }
            TagsUiState(tags.map { TagRow(it, countMap[it.id] ?: 0) })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagsUiState())

    fun create(name: String, color: Int, dupSeconds: Int, template: String?) =
        viewModelScope.launch { repo.create(name, color, dupSeconds, template) }

    fun rename(id: UUID, name: String) = viewModelScope.launch { repo.rename(id, name) }
    fun delete(id: UUID) = viewModelScope.launch { repo.delete(id) }
    fun setNoteTemplate(id: UUID, template: String?) =
        viewModelScope.launch { repo.setNoteTemplate(id, template) }

    /** Persist a new ordering of tags. Caller passes ids in display order. */
    fun reorder(orderedIds: List<UUID>) =
        viewModelScope.launch { repo.reorder(orderedIds) }

    fun moveUp(index: Int) {
        val cur = state.value.tags
        if (index <= 0 || index >= cur.size) return
        val ids = cur.map { it.tag.id }.toMutableList()
        val tmp = ids[index]
        ids[index] = ids[index - 1]
        ids[index - 1] = tmp
        reorder(ids)
    }

    fun moveDown(index: Int) {
        val cur = state.value.tags
        if (index < 0 || index >= cur.size - 1) return
        val ids = cur.map { it.tag.id }.toMutableList()
        val tmp = ids[index]
        ids[index] = ids[index + 1]
        ids[index + 1] = tmp
        reorder(ids)
    }
}
