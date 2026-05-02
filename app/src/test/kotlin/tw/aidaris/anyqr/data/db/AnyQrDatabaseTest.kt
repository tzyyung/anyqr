package tw.aidaris.anyqr.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class AnyQrDatabaseTest {
    private lateinit var db: AnyQrDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun insertScanAndReadBack() = runBlocking<Unit> {
        val scan = ScanEntity(
            id = UUID.randomUUID(), rawText = "hello", format = "QR_CODE",
            parsedType = "TEXT", parsedData = null, note = null, imageUri = null,
            pinned = false, createdAt = Instant.ofEpochMilli(1000),
        )
        db.scanDao().insert(scan)
        assertThat(db.scanDao().observeAll().first()).containsExactly(scan)
    }

    @Test
    fun cascadeDeletesScanTagOnTagDelete() = runBlocking<Unit> {
        val scan = ScanEntity(UUID.randomUUID(), "x", "QR_CODE", "TEXT", null, null, null, false, Instant.now())
        val tag = TagEntity(UUID.randomUUID(), "用餐", 0xFF0000, 0, null, Instant.now())
        db.scanDao().insert(scan); db.tagDao().insert(tag)
        db.scanTagDao().insert(ScanTagEntity(scan.id, tag.id, Instant.now(), "PICKER_AT_SCAN"))
        db.tagDao().delete(tag)
        assertThat(db.scanTagDao().tagIdsForScans(listOf(scan.id))).isEmpty()
    }
}
