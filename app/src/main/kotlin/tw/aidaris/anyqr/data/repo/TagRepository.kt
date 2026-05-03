package tw.aidaris.anyqr.data.repo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import tw.aidaris.anyqr.data.db.TagDao
import tw.aidaris.anyqr.data.db.TagEntity
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

const val INVOICE_TAG_NAME = "發票"

@Singleton
class TagRepository @Inject constructor(private val tagDao: TagDao) {
    fun observeAll(): Flow<List<TagEntity>> = tagDao.observeAll()
    suspend fun byId(id: UUID): TagEntity? = tagDao.byId(id)
    suspend fun byName(name: String): TagEntity? =
        tagDao.observeAll().first().firstOrNull { it.name == name }

    suspend fun create(name: String, color: Int, dupSeconds: Int, template: String?): UUID {
        val id = UUID.randomUUID()
        tagDao.insert(TagEntity(id, name, color, dupSeconds, template, Instant.now()))
        return id
    }

    suspend fun rename(id: UUID, newName: String) {
        val cur = tagDao.byId(id) ?: return
        tagDao.update(cur.copy(name = newName))
    }

    suspend fun setNoteTemplate(id: UUID, template: String?) {
        val cur = tagDao.byId(id) ?: return
        tagDao.update(cur.copy(noteTemplate = template))
    }

    suspend fun setDuplicateWindow(id: UUID, seconds: Int) {
        val cur = tagDao.byId(id) ?: return
        tagDao.update(cur.copy(duplicateWindowSeconds = seconds))
    }

    suspend fun delete(id: UUID) {
        val cur = tagDao.byId(id) ?: return
        tagDao.delete(cur)
    }

    /** Persist a new ordering. Caller passes ids in display order; sortOrder is
     *  assigned 0..N-1 so future inserts (default sortOrder=0) appear at the top
     *  unless the user reorders. */
    suspend fun reorder(orderedIds: List<UUID>) {
        orderedIds.forEachIndexed { idx, id -> tagDao.updateSortOrder(id, idx) }
    }

    suspend fun seedDefaultsIfEmpty() {
        if (tagDao.count() > 0) return
        val now = Instant.now()
        val defaults = listOf(
            Triple("用餐", 0xFFEF6C00.toInt(), "店名:\n地點:\n點了:\n評價:"),
            Triple("搭車", 0xFF1976D2.toInt(), "路線/工具:\n備註:"),
            Triple("上課", 0xFF7B1FA2.toInt(), "課程:\n分數:\n心得:"),
            Triple("工作", 0xFF388E3C.toInt(), "內容:\n結果:"),
            Triple("收集", 0xFF5D4037.toInt(), "來源:\n備註:"),
            Triple("票卷", 0xFFD32F2F.toInt(), "用途:\n地點:\n日期時間:\n座位:"),
            Triple("發票", 0xFF00838F.toInt(), "店家:\n品項:\n備註:"),
        )
        defaults.forEachIndexed { idx, (name, color, tpl) ->
            tagDao.insert(TagEntity(UUID.randomUUID(), name, color, 300, tpl, now, sortOrder = idx))
        }
    }
}
