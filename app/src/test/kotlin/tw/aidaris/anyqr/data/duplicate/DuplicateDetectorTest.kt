package tw.aidaris.anyqr.data.duplicate

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tw.aidaris.anyqr.data.db.AnyQrDatabase
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class DuplicateDetectorTest {
    private lateinit var db: AnyQrDatabase
    private lateinit var scanRepo: ScanRepository
    private lateinit var tagRepo: TagRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        scanRepo = ScanRepository(db.scanDao(), db.scanTagDao())
        tagRepo = TagRepository(db.tagDao())
    }

    @After
    fun tearDown() { db.close() }

    @Test
    fun zeroWindowAlwaysReturnsFalse() = runBlocking<Unit> {
        val id = tagRepo.create("a", 0, 0, null)
        addScan(id, "X", Instant.parse("2026-05-02T11:59:00Z"))
        val det = detectorAt("2026-05-02T12:00:00Z")
        assertThat(det.isDuplicate("X", id)).isFalse()
    }

    @Test
    fun negativeOneWindowMatchesAnyTime() = runBlocking<Unit> {
        val id = tagRepo.create("a", 0, -1, null)
        addScan(id, "X", Instant.parse("2020-01-01T00:00:00Z"))
        val det = detectorAt("2026-05-02T12:00:00Z")
        assertThat(det.isDuplicate("X", id)).isTrue()
    }

    @Test
    fun positiveWindowExcludesOlderEntries() = runBlocking<Unit> {
        val id = tagRepo.create("a", 0, 300, null)
        addScan(id, "X", Instant.parse("2026-05-02T11:50:00Z")) // 10 min ago
        val det = detectorAt("2026-05-02T12:00:00Z")
        assertThat(det.isDuplicate("X", id)).isFalse()
    }

    @Test
    fun positiveWindowMatchesRecent() = runBlocking<Unit> {
        val id = tagRepo.create("a", 0, 300, null)
        addScan(id, "X", Instant.parse("2026-05-02T11:58:00Z")) // 2 min ago
        val det = detectorAt("2026-05-02T12:00:00Z")
        assertThat(det.isDuplicate("X", id)).isTrue()
    }

    private suspend fun addScan(tagId: UUID, raw: String, at: Instant) {
        val s = ScanEntity(UUID.randomUUID(), raw, "QR_CODE", "TEXT", null, null, null, false, at)
        scanRepo.insert(s); scanRepo.applyTag(s.id, tagId, "PICKER_AT_SCAN")
    }

    private fun detectorAt(iso: String): DuplicateDetector =
        DuplicateDetector(scanRepo, tagRepo).also {
            it.clock = Clock.fixed(Instant.parse(iso), ZoneOffset.UTC)
        }
}
