package tw.aidaris.anyqr.ui.scanner

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.decode.BarcodeInput
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.repo.ScanRepository

@OptIn(ExperimentalCoroutinesApi::class)
class ScannerViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun barcodeInsertsScanAndUpdatesState() = runTest(dispatcher) {
        val repo = mockk<ScanRepository>(relaxed = true)
        val captured = slot<ScanEntity>()
        coEvery { repo.insert(capture(captured)) } returns Unit
        val vm = ScannerViewModel(ScanDecoder(), repo)

        vm.onBarcode(BarcodeInput("hello", ScanDecoder.FORMAT_QR_CODE, 1))
        advanceUntilIdle()

        assertThat(vm.state.value.lastRawText).isEqualTo("hello")
        assertThat(vm.state.value.todayCount).isEqualTo(1)
        assertThat(captured.captured.rawText).isEqualTo("hello")
    }
}
