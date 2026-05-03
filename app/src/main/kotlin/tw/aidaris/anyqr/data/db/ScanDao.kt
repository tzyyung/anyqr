package tw.aidaris.anyqr.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.util.UUID

@Dao
interface ScanDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(scan: ScanEntity)

    @Update
    suspend fun update(scan: ScanEntity)

    @Query("DELETE FROM scans WHERE id = :id")
    suspend fun delete(id: UUID)

    @Query("SELECT * FROM scans WHERE id = :id")
    suspend fun byId(id: UUID): ScanEntity?

    @Query("SELECT * FROM scans ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ScanEntity>>

    @Query(
        """SELECT s.* FROM scans s
           INNER JOIN scan_tags st ON st.scanId = s.id
           WHERE st.tagId = :tagId
           ORDER BY s.pinned DESC, s.createdAt DESC"""
    )
    fun observeByTag(tagId: UUID): Flow<List<ScanEntity>>

    @Query(
        """SELECT EXISTS(
              SELECT 1 FROM scan_tags st
              INNER JOIN scans s ON s.id = st.scanId
              WHERE st.tagId = :tagId AND s.rawText = :rawText AND s.createdAt >= :since
           )"""
    )
    suspend fun existsRecentInTag(tagId: UUID, rawText: String, since: Instant): Boolean

    @Query("UPDATE scans SET note = :note WHERE id = :id")
    suspend fun updateNote(id: UUID, note: String?)

    @Query("UPDATE scans SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: UUID, pinned: Boolean)

    @Query("UPDATE scans SET sessionId = :sessionId WHERE id IN (:ids)")
    suspend fun setSessionForIds(ids: List<UUID>, sessionId: String)

    @Query("UPDATE scans SET parsedData = :json WHERE id = :id")
    suspend fun updateParsedData(id: UUID, json: String?)

    /**
     * Returns true if any scan's rawText already represents this Taiwan e-invoice
     * number, in either form:
     *  - Left QR: rawText starts with the 10-char number "AB12345678…"
     *  - 1D barcode: rawText is exactly 15 chars "_____AB12345678" (5 period
     *    + 10 invoice). LIKE pattern uses 5 underscores as wildcards.
     *
     * [invoice10] is the dashless form, e.g. "AB12345678".
     */
    @Query(
        """SELECT EXISTS(
              SELECT 1 FROM scans
              WHERE rawText LIKE :invoice10 || '%'
                 OR rawText LIKE '_____' || :invoice10
           )"""
    )
    suspend fun existsByInvoiceNumber(invoice10: String): Boolean

    /** True iff a *left QR* scan for this invoice already exists. Lets callers
     *  distinguish "we have full data" from "we only have the barcode stub". */
    @Query(
        """SELECT EXISTS(
              SELECT 1 FROM scans
              WHERE rawText LIKE :invoice10 || '%'
                AND length(rawText) >= 77
           )"""
    )
    suspend fun existsLeftQrByInvoiceNumber(invoice10: String): Boolean

    /** True iff any prior scan has this exact rawText. Used for right-QR dedupe
     *  (right QRs carry no invoice number so the LIKE-based query above can't
     *  catch them). */
    @Query("SELECT EXISTS(SELECT 1 FROM scans WHERE rawText = :raw)")
    suspend fun existsByRawText(raw: String): Boolean
}
