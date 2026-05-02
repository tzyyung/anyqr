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

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class TagRepositoryTest {
    private lateinit var db: AnyQrDatabase
    private lateinit var repo: TagRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = TagRepository(db.tagDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun seedsDefaultsAndIsIdempotent() = runBlocking<Unit> {
        repo.seedDefaultsIfEmpty()
        repo.seedDefaultsIfEmpty()
        val tags = repo.observeAll().first().map { it.name }
        assertThat(tags).containsExactly("用餐", "搭車", "上課", "工作", "收集", "票卷", "發票")
    }

    @Test
    fun renameUpdatesTag() = runBlocking<Unit> {
        val id = repo.create("X", 0, 60, null)
        repo.rename(id, "Y")
        assertThat(repo.byId(id)?.name).isEqualTo("Y")
    }
}
