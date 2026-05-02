package tw.aidaris.anyqr.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [ScanEntity::class, TagEntity::class, ScanTagEntity::class, SellerEntity::class],
    version = 3,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AnyQrDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao
    abstract fun tagDao(): TagDao
    abstract fun scanTagDao(): ScanTagDao
    abstract fun sellerDao(): SellerDao
}
