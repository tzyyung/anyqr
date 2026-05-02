package tw.aidaris.anyqr.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import tw.aidaris.anyqr.data.db.AnyQrDatabase

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext ctx: Context): AnyQrDatabase =
        Room.databaseBuilder(ctx, AnyQrDatabase::class.java, "anyqr.db")
            // Personal-use app: schema migrations are not worth the effort during early
            // iteration. fallback wipes data on schema bumps; user can clear from Settings.
            .fallbackToDestructiveMigration()
            .build()

    @Provides fun scanDao(db: AnyQrDatabase) = db.scanDao()
    @Provides fun tagDao(db: AnyQrDatabase) = db.tagDao()
    @Provides fun scanTagDao(db: AnyQrDatabase) = db.scanTagDao()
    @Provides fun sellerDao(db: AnyQrDatabase) = db.sellerDao()
}
