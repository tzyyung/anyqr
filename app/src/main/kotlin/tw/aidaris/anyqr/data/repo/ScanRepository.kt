package tw.aidaris.anyqr.data.repo

import kotlinx.coroutines.flow.Flow
import tw.aidaris.anyqr.data.db.ScanDao
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.ScanTagDao
import tw.aidaris.anyqr.data.db.ScanTagEntity
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScanRepository @Inject constructor(
    private val scanDao: ScanDao,
    private val scanTagDao: ScanTagDao,
) {
    fun observeAll(): Flow<List<ScanEntity>> = scanDao.observeAll()
    fun observeByTag(tagId: UUID): Flow<List<ScanEntity>> = scanDao.observeByTag(tagId)
    suspend fun byId(id: UUID): ScanEntity? = scanDao.byId(id)

    suspend fun insert(scan: ScanEntity) = scanDao.insert(scan)
    suspend fun delete(id: UUID) = scanDao.delete(id)
    suspend fun updateNote(id: UUID, note: String?) = scanDao.updateNote(id, note)
    suspend fun setPinned(id: UUID, pinned: Boolean) = scanDao.setPinned(id, pinned)

    suspend fun applyTag(scanId: UUID, tagId: UUID, via: String) =
        scanTagDao.insert(ScanTagEntity(scanId, tagId, Instant.now(), via))

    suspend fun removeTag(scanId: UUID, tagId: UUID) = scanTagDao.delete(scanId, tagId)

    fun observeTagIds(scanId: UUID): Flow<List<UUID>> =
        scanTagDao.observeTagIdsForScan(scanId)

    suspend fun isRecentDuplicate(tagId: UUID, rawText: String, since: Instant): Boolean =
        scanDao.existsRecentInTag(tagId, rawText, since)
}
