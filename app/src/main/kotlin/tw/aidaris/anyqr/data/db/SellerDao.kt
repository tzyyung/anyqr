package tw.aidaris.anyqr.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SellerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(seller: SellerEntity)

    @Query("SELECT * FROM sellers WHERE taxId = :taxId")
    suspend fun byTaxId(taxId: String): SellerEntity?

    @Query("SELECT * FROM sellers WHERE taxId = :taxId")
    fun observeByTaxId(taxId: String): Flow<SellerEntity?>

    @Query("SELECT * FROM sellers ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<SellerEntity>>

    @Query("DELETE FROM sellers WHERE taxId = :taxId")
    suspend fun delete(taxId: String)
}
