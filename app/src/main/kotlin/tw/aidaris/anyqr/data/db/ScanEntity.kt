package tw.aidaris.anyqr.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.util.UUID

@Entity(tableName = "scans")
data class ScanEntity(
    @PrimaryKey val id: UUID,
    val rawText: String,
    val format: String,
    val parsedType: String,
    val parsedData: String?,
    val note: String?,
    val imageUri: String?,
    val pinned: Boolean,
    val createdAt: Instant,
)
