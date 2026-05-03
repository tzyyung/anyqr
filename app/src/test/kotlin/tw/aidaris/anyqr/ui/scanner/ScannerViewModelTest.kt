package tw.aidaris.anyqr.ui.scanner

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tw.aidaris.anyqr.data.db.AnyQrDatabase
import tw.aidaris.anyqr.data.decode.BarcodeInput
import tw.aidaris.anyqr.data.decode.EInvoiceParser
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.SellerRepository
import tw.aidaris.anyqr.data.repo.TagRepository

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ScannerViewModelTest {

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun newVm(): Triple<ScannerViewModel, ScanRepository, AnyQrDatabase> {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        val scanRepo = ScanRepository(db.scanDao(), db.scanTagDao())
        val tagRepo = TagRepository(db.tagDao())
        val vm = ScannerViewModel(
            decoder = ScanDecoder(),
            scanRepo = scanRepo,
            tagRepo = tagRepo,
            imageStore = mockk(relaxed = true),
            imageScanner = mockk(relaxed = true),
            invoiceOcr = mockk(relaxed = true),
            eInvoiceParser = EInvoiceParser(),
            sellerRepo = SellerRepository(db.sellerDao()),
            settings = mockk(relaxed = true) {
                every { hapticOnCompleteFlow } returns kotlinx.coroutines.flow.flowOf(false)
                every { soundOnCompleteFlow } returns kotlinx.coroutines.flow.flowOf(false)
                every { postBatchCooldownSecondsFlow } returns kotlinx.coroutines.flow.flowOf(0)
            },
        )
        return Triple(vm, scanRepo, db)
    }

    private suspend fun ScannerViewModel.awaitPendingCount(expected: Int) {
        withTimeoutOrNull(2_000) {
            while (state.value.pendingCount != expected) kotlinx.coroutines.yield()
        }
    }

    /**
     * Wrap each test body so the VM's long-running collect job and the in-memory
     * Room db ALWAYS get cleaned up — including when assertions throw. Otherwise
     * the next test's Dispatchers.setMain races with the previous test's still-
     * active collect (Room IO threads) and we get sporadic
     * "Dispatchers.Main is used concurrently" / "SQLiteConnectionPool closed"
     * failures depending on test ordering.
     */
    private fun vmTest(body: suspend (ScannerViewModel, ScanRepository, AnyQrDatabase) -> Unit) =
        runTest {
            val (vm, repo, db) = newVm()
            try {
                body(vm, repo, db)
            } finally {
                vm.closeForTest()
                db.close()
            }
        }

    @Test
    fun firstScanCreatesPendingBatchOfOne() = vmTest { vm, _, _ ->
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(1)
        assertThat(vm.state.value.pendingCount).isEqualTo(1)
        assertThat(vm.state.value.accumulating).isFalse()
    }

    @Test
    fun secondScanIsIgnoredUntilUserResponds() = vmTest { vm, _, _ ->
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(1)
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("bar", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        kotlinx.coroutines.yield()
        assertThat(vm.state.value.pendingCount).isEqualTo(1)
    }

    @Test
    fun continueAccumulatingThenSecondScanAddsToBatch() = vmTest { vm, _, _ ->
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(1)
        vm.continueAccumulating()
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("bar", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(2)
        assertThat(vm.state.value.pendingCount).isEqualTo(2)
        assertThat(vm.state.value.accumulating).isFalse()
    }

    @Test
    fun duplicateRawWithinBatchIsDeduped() = vmTest { vm, _, _ ->
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(1)
        vm.continueAccumulating()
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        kotlinx.coroutines.yield()
        assertThat(vm.state.value.pendingCount).isEqualTo(1)
    }

    @Test
    fun skipBatchClearsPending() = vmTest { vm, _, _ ->
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(1)
        vm.skipBatch()
        vm.awaitPendingCount(0)
        assertThat(vm.state.value.pendingCount).isEqualTo(0)
    }

    @Test
    fun applyTagToBatchClearsPending() = vmTest { vm, _, db ->
        val tagRepo = TagRepository(db.tagDao())
        val tagId = tagRepo.create("發票", 0, 0, null)
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("foo", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(1)
        vm.continueAccumulating()
        vm.onBarcodes(listOf(DetectedBarcode(BarcodeInput("bar", ScanDecoder.FORMAT_QR_CODE, 1), null)))
        vm.awaitPendingCount(2)
        vm.applyTagToBatch(tagId)
        vm.awaitPendingCount(0)
        assertThat(vm.state.value.pendingCount).isEqualTo(0)
    }
}
