package tw.aidaris.anyqr.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class TagScanCount(val tagId: UUID, val scanCount: Int)

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: TagEntity)

    @Update
    suspend fun update(tag: TagEntity)

    @Delete
    suspend fun delete(tag: TagEntity)

    @Query("SELECT * FROM tags ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("UPDATE tags SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: UUID, sortOrder: Int)

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun byId(id: UUID): TagEntity?

    @Query("SELECT COUNT(*) FROM tags")
    suspend fun count(): Int

    @Query(
        """SELECT t.id AS tagId, COUNT(st.scanId) AS scanCount
           FROM tags t LEFT JOIN scan_tags st ON st.tagId = t.id
           GROUP BY t.id"""
    )
    fun observeScanCounts(): Flow<List<TagScanCount>>
}
