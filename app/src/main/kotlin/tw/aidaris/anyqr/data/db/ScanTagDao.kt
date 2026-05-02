package tw.aidaris.anyqr.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface ScanTagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(link: ScanTagEntity)

    @Query("DELETE FROM scan_tags WHERE scanId = :scanId AND tagId = :tagId")
    suspend fun delete(scanId: UUID, tagId: UUID)

    @Query("SELECT tagId FROM scan_tags WHERE scanId = :scanId")
    fun observeTagIdsForScan(scanId: UUID): Flow<List<UUID>>

    @Query("SELECT tagId FROM scan_tags WHERE scanId IN (:scanIds)")
    suspend fun tagIdsForScans(scanIds: List<UUID>): List<UUID>

    @Query("SELECT * FROM scan_tags")
    fun observeAll(): Flow<List<ScanTagEntity>>
}
