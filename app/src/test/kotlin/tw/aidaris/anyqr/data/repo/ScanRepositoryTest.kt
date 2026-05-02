package tw.aidaris.anyqr.data.repo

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
import tw.aidaris.anyqr.data.db.AnyQrDatabase
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.TagEntity
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ScanRepositoryTest {
    private lateinit var db: AnyQrDatabase
    private lateinit var repo: ScanRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = ScanRepository(db.scanDao(), db.scanTagDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun isRecentDuplicateReturnsTrueWithinWindow() = runBlocking<Unit> {
        val tag = TagEntity(UUID.randomUUID(), "用餐", 0, 300, null, Instant.now())
        db.tagDao().insert(tag)
        val now = Instant.parse("2026-05-02T12:00:00Z")
        val scan = ScanEntity(UUID.randomUUID(), "TKT-1", "QR_CODE", "TEXT", null, null, null, false, now)
        repo.insert(scan); repo.applyTag(scan.id, tag.id, "PICKER_AT_SCAN")
        val since = now.minusSeconds(60)
        assertThat(repo.isRecentDuplicate(tag.id, "TKT-1", since)).isTrue()
        assertThat(repo.isRecentDuplicate(tag.id, "TKT-2", since)).isFalse()
    }

    @Test
    fun observeByTagOrdersPinnedFirst() = runBlocking<Unit> {
        val tag = TagEntity(UUID.randomUUID(), "搭車", 0, 0, null, Instant.now())
        db.tagDao().insert(tag)
        val pinnedOlder = ScanEntity(
            UUID.randomUUID(), "A", "QR_CODE", "TEXT", null, null, null, true,
            Instant.parse("2026-05-01T10:00:00Z"),
        )
        val unpinnedNewer = ScanEntity(
            UUID.randomUUID(), "B", "QR_CODE", "TEXT", null, null, null, false,
            Instant.parse("2026-05-02T10:00:00Z"),
        )
        repo.insert(pinnedOlder); repo.insert(unpinnedNewer)
        repo.applyTag(pinnedOlder.id, tag.id, "PICKER_AT_SCAN")
        repo.applyTag(unpinnedNewer.id, tag.id, "PICKER_AT_SCAN")
        val list = repo.observeByTag(tag.id).first()
        assertThat(list.first().id).isEqualTo(pinnedOlder.id)
    }
}
