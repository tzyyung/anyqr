package tw.aidaris.anyqr.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant
import java.util.UUID

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey val id: UUID,
    val name: String,
    val color: Int,
    val duplicateWindowSeconds: Int,
    val noteTemplate: String?,
    val createdAt: Instant,
    /** Lower comes first. Allows manual reorder via drag in TagsScreen. */
    val sortOrder: Int = 0,
)
