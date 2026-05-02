package tw.aidaris.anyqr.data.repo

import kotlinx.coroutines.flow.Flow
import tw.aidaris.anyqr.data.db.SellerDao
import tw.aidaris.anyqr.data.db.SellerEntity
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SellerRepository @Inject constructor(private val dao: SellerDao) {
    suspend fun byTaxId(taxId: String): SellerEntity? = dao.byTaxId(taxId)
    fun observeByTaxId(taxId: String): Flow<SellerEntity?> = dao.observeByTaxId(taxId)
    suspend fun rename(taxId: String, name: String) =
        dao.upsert(SellerEntity(taxId, name, Instant.now()))
    suspend fun delete(taxId: String) = dao.delete(taxId)
}
