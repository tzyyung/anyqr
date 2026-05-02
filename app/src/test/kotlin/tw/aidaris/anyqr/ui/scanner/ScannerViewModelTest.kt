package tw.aidaris.anyqr.ui.scanner

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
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
import tw.aidaris.anyqr.data.decode.BarcodeInput
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ScannerViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun barcodeWithoutActiveTagPutsScanIntoPendingState() = runTest(dispatcher) {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        val scanRepo = ScanRepository(db.scanDao(), db.scanTagDao())
        val tagRepo = TagRepository(db.tagDao())
        val settings = mockk<SettingsStore>(relaxed = true)
        every { settings.activeTagId } returns flowOf(null)

        val vm = ScannerViewModel(
            ScanDecoder(), scanRepo, tagRepo, settings,
            imageStore = mockk(relaxed = true),
            imageScanner = mockk(relaxed = true),
            duplicateDetector = mockk(relaxed = true),
            eInvoiceParser = tw.aidaris.anyqr.data.decode.EInvoiceParser(),
        )
        vm.state.test {
            // Drain initial state and any in-flight init emissions until we see activeTagId == null.
            var seen = awaitItem()
            while (seen.activeTagId != null) seen = awaitItem()
            vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
            // Wait for the emission that carries pendingScanId.
            var withPending = awaitItem()
            while (withPending.pendingScanId == null) withPending = awaitItem()
            assertThat(withPending.pendingScanId).isNotNull()
            cancelAndIgnoreRemainingEvents()
        }
        db.close()
    }

    @Test
    fun barcodeWithActiveTagAutoTagsAndSkipsPicker() = runTest(dispatcher) {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        val scanRepo = ScanRepository(db.scanDao(), db.scanTagDao())
        val tagRepo = TagRepository(db.tagDao())
        val tagId = tagRepo.create("用餐", 0, 60, null)
        val settings = mockk<SettingsStore>(relaxed = true)
        every { settings.activeTagId } returns flowOf(tagId)
        coEvery { settings.setActiveTag(any()) } returns Unit

        val vm = ScannerViewModel(
            ScanDecoder(), scanRepo, tagRepo, settings,
            imageStore = mockk(relaxed = true),
            imageScanner = mockk(relaxed = true),
            duplicateDetector = mockk(relaxed = true),
            eInvoiceParser = tw.aidaris.anyqr.data.decode.EInvoiceParser(),
        )
        vm.state.test {
            var seen = awaitItem()
            while (seen.activeTagId != tagId) seen = awaitItem()
            vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("bar", ScanDecoder.FORMAT_QR_CODE, 1), null)))
            // Confirm a state lands where lastRawText updates but pendingScanId stays null.
            var after = awaitItem()
            while (after.lastRawText != "bar") after = awaitItem()
            assertThat(after.pendingScanId).isNull()
            cancelAndIgnoreRemainingEvents()
        }
        db.close()
    }
}
