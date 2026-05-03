package tw.aidaris.anyqr.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.mockk.mockk
import tw.aidaris.anyqr.data.export.CsvExporter
import tw.aidaris.anyqr.data.lottery.LotteryService
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tw.aidaris.anyqr.data.db.AnyQrDatabase
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.Instant
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class InboxViewModelTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun groupsScansByLocalDateLabels() = runTest {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        val repo = ScanRepository(db.scanDao(), db.scanTagDao())
        // Anchor "today" at noon to avoid the day-boundary flakiness when the test runs
        // close to midnight (where now-26h could land 2 calendar days back).
        val zone = java.time.ZoneId.systemDefault()
        val todayNoon = java.time.LocalDate.now(zone).atTime(12, 0).atZone(zone).toInstant()
        val yesterdayNoon = todayNoon.minusSeconds(24 * 60 * 60L)
        repo.insert(ScanEntity(UUID.randomUUID(), "A", "QR_CODE", "TEXT", null, null, null, false, todayNoon))
        repo.insert(ScanEntity(UUID.randomUUID(), "B", "QR_CODE", "TEXT", null, null, null, false, yesterdayNoon))

        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val vm = InboxViewModel(
            repo, db.scanTagDao(), db.tagDao(), CsvExporter(), mockk<LotteryService>(), ctx,
        )

        vm.state.test {
            // First emission is the initial empty state.
            assertThat(awaitItem().sections).isEmpty()
            // Once the upstream Flow propagates, we get the populated grouping.
            val populated = awaitItem()
            assertThat(populated.sections.map { it.label })
                .containsAtLeast("今天", "昨天").inOrder()
            cancelAndIgnoreRemainingEvents()
        }
        db.close()
    }
}
