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
    suspend fun updateParsedData(id: UUID, json: String?) = scanDao.updateParsedData(id, json)

    suspend fun applyTag(scanId: UUID, tagId: UUID, via: String) =
        scanTagDao.insert(ScanTagEntity(scanId, tagId, Instant.now(), via))

    suspend fun removeTag(scanId: UUID, tagId: UUID) = scanTagDao.delete(scanId, tagId)

    /** Replace all tags on [scanId] with [newTagId] (or none if null). */
    suspend fun replaceTags(scanId: UUID, newTagId: UUID?, via: String) {
        val current = scanTagDao.tagIdsForScans(listOf(scanId))
        current.forEach { scanTagDao.delete(scanId, it) }
        if (newTagId != null) {
            scanTagDao.insert(ScanTagEntity(scanId, newTagId, Instant.now(), via))
        }
    }

    fun observeTagIds(scanId: UUID): Flow<List<UUID>> =
        scanTagDao.observeTagIdsForScan(scanId)

    suspend fun isRecentDuplicate(tagId: UUID, rawText: String, since: Instant): Boolean =
        scanDao.existsRecentInTag(tagId, rawText, since)

    /** True if any prior scan represents this e-invoice number (left QR or barcode form). */
    suspend fun existsByInvoiceNumber(invoice10: String): Boolean =
        scanDao.existsByInvoiceNumber(invoice10)

    /** True iff a *left QR* (full data) scan for this invoice exists. */
    suspend fun existsLeftQrByInvoiceNumber(invoice10: String): Boolean =
        scanDao.existsLeftQrByInvoiceNumber(invoice10)

    /** True iff any prior scan has this exact rawText (used for right-QR dedupe). */
    suspend fun existsByRawText(raw: String): Boolean =
        scanDao.existsByRawText(raw)

    /**
     * Apply a sessionId to all [scanIds] and (optionally) tag them all with [tagId].
     * Used when the user finishes a batch by tapping a chip or 略過.
     */
    suspend fun applySessionAndTag(scanIds: List<UUID>, sessionId: String, tagId: UUID?, via: String) {
        if (scanIds.isEmpty()) return
        scanDao.setSessionForIds(scanIds, sessionId)
        if (tagId != null) {
            val now = Instant.now()
            scanIds.forEach { scanId ->
                scanTagDao.insert(ScanTagEntity(scanId, tagId, now, via))
            }
        }
    }
}
