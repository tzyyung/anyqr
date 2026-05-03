package tw.aidaris.anyqr.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.export.CsvExporter
import tw.aidaris.anyqr.data.lottery.LotteryService
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.Instant
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class InboxFilterAndMergeTest {

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun newVm(): Pair<InboxViewModel, AnyQrDatabase> {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AnyQrDatabase::class.java
        ).allowMainThreadQueries().build()
        val repo = ScanRepository(db.scanDao(), db.scanTagDao())
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val vm = InboxViewModel(
            repo, db.scanTagDao(), db.tagDao(), CsvExporter(), mockk<LotteryService>(), ctx,
        )
        return vm to db
    }

    private fun scan(rawText: String, tagsAttached: List<TagEntity> = emptyList()): InboxRow {
        val s = ScanEntity(
            id = UUID.randomUUID(),
            rawText = rawText,
            format = "QR_CODE",
            parsedType = "TEXT",
            parsedData = null,
            note = null,
            imageUri = null,
            pinned = false,
            createdAt = Instant.now(),
        )
        return InboxRow(scan = s, tags = tagsAttached)
    }

    private fun tag(name: String) = TagEntity(
        id = UUID.randomUUID(), name = name, color = 0,
        duplicateWindowSeconds = 0, noteTemplate = null,
        createdAt = Instant.now(),
    )

    @Test fun applyFilter_all_returnsEverything() {
        val (vm, db) = newVm()
        val rows = listOf(scan("https://a"), scan("hello"))
        assertThat(vm.applyFilter(rows, InboxFilter.All)).hasSize(2)
        db.close()
    }

    @Test fun applyFilter_byTag_keepsOnlyMatching() {
        val (vm, db) = newVm()
        val dining = tag("用餐")
        val transit = tag("搭車")
        val rows = listOf(
            scan("a", listOf(dining)),
            scan("b", listOf(transit)),
            scan("c", listOf(dining, transit)),
            scan("d", emptyList()),
        )
        val filtered = vm.applyFilter(rows, InboxFilter.ByTag(dining.id))
        assertThat(filtered.map { it.scan.rawText }).containsExactly("a", "c")
        db.close()
    }

    @Test fun applyFilter_untagged_excludesTagged() {
        val (vm, db) = newVm()
        val t = tag("用餐")
        val rows = listOf(scan("a", listOf(t)), scan("b", emptyList()))
        val filtered = vm.applyFilter(rows, InboxFilter.Untagged)
        assertThat(filtered.map { it.scan.rawText }).containsExactly("b")
        db.close()
    }

    @Test fun applyFilter_urlOnly_keepsHttps() {
        val (vm, db) = newVm()
        val rows = listOf(
            scan("https://example.com"),
            scan("HTTP://example.com"),  // case-insensitive
            scan("plain text"),
            scan("**rightqr"),
        )
        val filtered = vm.applyFilter(rows, InboxFilter.UrlOnly)
        assertThat(filtered.map { it.scan.rawText })
            .containsExactly("https://example.com", "HTTP://example.com")
        db.close()
    }

    @Test fun mergeInvoicePairs_collapsesDuplicateLeftIntoEarliest() {
        val (vm, db) = newVm()
        // Same invoice number, scanned twice 30s apart — second should be hidden,
        // earliest kept, allScanIds carries both.
        val left = "AB12345678" + "1130601" + "9876" + "00000064" + "00000064" +
            "00000000" + "12345678" + "ABCDABCDABCDABCDABCDABCD" +
            ":**********:1:1:1:鉛筆:1:50"
        val now = Instant.now()
        val s1 = ScanEntity(
            UUID.randomUUID(), left, "QR_CODE", "TEXT", null, null, null, false, now,
        )
        val s2 = ScanEntity(
            UUID.randomUUID(), left, "QR_CODE", "TEXT", null, null, null, false,
            now.plusSeconds(30),
        )
        val rows = vm.mergeInvoicePairs(listOf(s1, s2), emptyMap())
        assertThat(rows).hasSize(1)
        // Earliest (s1) is kept as primary
        assertThat(rows[0].scan.id).isEqualTo(s1.id)
        // allScanIds contains both
        assertThat(rows[0].allScanIds).containsExactly(s1.id, s2.id)
        db.close()
    }

    @Test fun mergeInvoicePairs_attachesRightQrAsMate() {
        val (vm, db) = newVm()
        val left = "AB12345678" + "1130601" + "9876" + "00000064" + "00000064" +
            "00000000" + "12345678" + "ABCDABCDABCDABCDABCDABCD" +
            ":**********:1:2:1:鉛筆:1:50"
        val right = "**橡皮擦:1:14"
        val now = Instant.now()
        val leftScan = ScanEntity(
            UUID.randomUUID(), left, "QR_CODE", "TEXT", null, null, null, false, now,
        )
        val rightScan = ScanEntity(
            UUID.randomUUID(), right, "QR_CODE", "TEXT", null, null, null, false,
            now.plusSeconds(2),  // within 10s window
        )
        val rows = vm.mergeInvoicePairs(listOf(leftScan, rightScan), emptyMap())
        assertThat(rows).hasSize(1)
        assertThat(rows[0].scan.id).isEqualTo(leftScan.id)
        assertThat(rows[0].mergedRightScans.map { it.id }).containsExactly(rightScan.id)
        assertThat(rows[0].allScanIds).containsExactly(leftScan.id, rightScan.id)
        // Items combined from both
        assertThat(rows[0].mergedRightItems.map { it.name }).containsExactly("橡皮擦")
        db.close()
    }

    @Test fun mergeInvoicePairs_collapsesAcrossDifferentSessions() {
        val (vm, db) = newVm()
        val left = "AB12345678" + "1130601" + "9876" + "00000064" + "00000064" +
            "00000000" + "12345678" + "ABCDABCDABCDABCDABCDABCD" +
            ":**********:1:1:1:鉛筆:1:50"
        val now = Instant.now()
        // Same invoice number scanned in TWO different sessions (e.g. user
        // accidentally scanned the same receipt in two separate batches with
        // 30s+ gap). Without the cross-session collapse pass, this would render
        // as two inbox rows.
        val s1 = ScanEntity(
            UUID.randomUUID(), left, "QR_CODE", "TEXT", null, null, null, false,
            now, sessionId = "session-A",
        )
        val s2 = ScanEntity(
            UUID.randomUUID(), left, "QR_CODE", "TEXT", null, null, null, false,
            now.plusSeconds(120), sessionId = "session-B",
        )
        val rows = vm.mergeInvoicePairs(listOf(s1, s2), emptyMap())
        assertThat(rows).hasSize(1)
        assertThat(rows[0].scan.id).isEqualTo(s1.id)  // earliest kept
        assertThat(rows[0].allScanIds).containsExactly(s1.id, s2.id)
        db.close()
    }

    @Test fun mergeInvoicePairs_collapsesPaperInvoiceAcrossSessions() {
        val (vm, db) = newVm()
        val now = Instant.now()
        // Same paper invoice (AB-12345678) scanned twice in different sessions.
        // Without paper-aware invoiceOf(), they'd render as two inbox rows.
        val s1 = ScanEntity(
            UUID.randomUUID(), "AB12345678", "UNKNOWN", "TEXT",
            parsedData = """{"periodCode":"11502","kind":"paper"}""",
            note = null, imageUri = null, pinned = false,
            createdAt = now, sessionId = "session-A",
        )
        val s2 = ScanEntity(
            UUID.randomUUID(), "AB12345678", "UNKNOWN", "TEXT",
            parsedData = """{"periodCode":"11502","kind":"paper"}""",
            note = null, imageUri = null, pinned = false,
            createdAt = now.plusSeconds(60 * 60),  // 1 hour later
            sessionId = "session-B",
        )
        val rows = vm.mergeInvoicePairs(listOf(s1, s2), emptyMap())
        assertThat(rows).hasSize(1)
        assertThat(rows[0].allScanIds).containsExactly(s1.id, s2.id)
        db.close()
    }

    @Test fun mergeInvoicePairs_attachesBarcodeByInvoiceNumberRegardlessOfTime() {
        val (vm, db) = newVm()
        val left = "AB12345678" + "1130601" + "9876" + "00000064" + "00000064" +
            "00000000" + "12345678" + "ABCDABCDABCDABCDABCDABCD" +
            ":**********:1:1:1:鉛筆:1:50"
        // 15-char e-invoice barcode for AB-12345678 in period 11302 (民國113年2期)
        val barcode = "11302AB12345678"
        val now = Instant.now()
        val leftScan = ScanEntity(
            UUID.randomUUID(), left, "QR_CODE", "TEXT", null, null, null, false, now,
        )
        val barcodeScan = ScanEntity(
            UUID.randomUUID(), barcode, "CODE_39", "TEXT", null, null, null, false,
            now.plusSeconds(600),  // 10 min later — outside time window, but invoice num matches
        )
        val rows = vm.mergeInvoicePairs(listOf(leftScan, barcodeScan), emptyMap())
        assertThat(rows).hasSize(1)
        assertThat(rows[0].mergedRightScans.map { it.id }).containsExactly(barcodeScan.id)
        db.close()
    }
}
