package tw.aidaris.anyqr.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(tableName = "sellers")
data class SellerEntity(
    @PrimaryKey val taxId: String,    // 8-digit Taiwan unified business number
    val name: String,
    val updatedAt: Instant,
)
