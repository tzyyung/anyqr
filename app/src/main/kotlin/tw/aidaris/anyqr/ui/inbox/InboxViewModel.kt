package tw.aidaris.anyqr.ui.inbox

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.ScanTagDao
import tw.aidaris.anyqr.data.db.TagDao
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.decode.EInvoiceItem
import tw.aidaris.anyqr.data.decode.EInvoiceParser
import tw.aidaris.anyqr.data.export.CsvExporter
import tw.aidaris.anyqr.data.export.ExportRow
import tw.aidaris.anyqr.data.lottery.LotteryService
import tw.aidaris.anyqr.data.lottery.matchInvoice
import tw.aidaris.anyqr.data.repo.ScanRepository
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

data class InboxRow(
    val scan: ScanEntity,
    val tags: List<TagEntity>,
    /** Right-QR scans that are part of the same physical receipt as [scan] (a left QR). */
    val mergedRightScans: List<ScanEntity> = emptyList(),
    val mergedRightItems: List<EInvoiceItem> = emptyList(),
    /** Other scans (e.g. 1D barcodes) sharing the same sessionId as [scan]. */
    val mergedOtherScans: List<ScanEntity> = emptyList(),
    /** Every scan tied to this logical receipt — primary + merged + duplicate
     *  left-QRs that were collapsed in the inbox. Used by delete so 整張 vanishes. */
    val allScanIds: List<UUID> = listOf(scan.id),
)
data class DateSection(val label: String, val rows: List<InboxRow>)

sealed interface InboxFilter {
    data object All : InboxFilter
    data class ByTag(val tagId: UUID) : InboxFilter
    data object Untagged : InboxFilter
    data object UrlOnly : InboxFilter
}

data class InboxUiState(
    val sections: List<DateSection> = emptyList(),
    val selectedIds: Set<UUID> = emptySet(),
    val allTags: List<TagEntity> = emptyList(),
    val filter: InboxFilter = InboxFilter.All,
    val totalCount: Int = 0,
    val message: String? = null,
)

data class BulkWin(
    val invoiceNumberWithDash: String,
    val periodCode: String,
    val ntdWon: Long,
    val isPaper: Boolean,
)

data class PeriodCheckSummary(
    val periodCode: String,
    val invoiceCount: Int,
    /** False = period code not in the XML feed (yet to be drawn, or aged out). */
    val xmlAvailable: Boolean,
    val winCount: Int,
)

data class BulkLotteryResult(
    val checking: Boolean = false,
    val totalEligible: Int = 0,
    val wins: List<BulkWin> = emptyList(),
    val totalNtdWon: Long = 0,
    val errorMessage: String? = null,
    /** Set to true once a check has finished (success or failure) so the UI can decide to show results. */
    val finished: Boolean = false,
    /** Per-period breakdown so the user can see which periods were actually
     *  matched vs missing from the XML. */
    val periodSummary: List<PeriodCheckSummary> = emptyList(),
)

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val scanRepo: ScanRepository,
    private val scanTagDao: ScanTagDao,
    private val tagDao: TagDao,
    private val exporter: CsvExporter,
    private val lotteryService: LotteryService,
    @ApplicationContext private val ctx: Context,
) : ViewModel() {

    private val selected = MutableStateFlow<Set<UUID>>(emptySet())
    private val filter = MutableStateFlow<InboxFilter>(InboxFilter.All)
    private val _bulkLottery = MutableStateFlow(BulkLotteryResult())
    val bulkLottery: StateFlow<BulkLotteryResult> = _bulkLottery.asStateFlow()

    val state: StateFlow<InboxUiState> = combine(
        scanRepo.observeAll(),
        scanTagDao.observeAll(),
        tagDao.observeAll(),
        selected,
        filter,
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val scans = args[0] as List<ScanEntity>
        @Suppress("UNCHECKED_CAST")
        val links = args[1] as List<tw.aidaris.anyqr.data.db.ScanTagEntity>
        @Suppress("UNCHECKED_CAST")
        val tags = args[2] as List<TagEntity>
        @Suppress("UNCHECKED_CAST")
        val sel = args[3] as Set<UUID>
        val f = args[4] as InboxFilter
        val tagById = tags.associateBy { it.id }
        val tagsByScan: Map<UUID, List<TagEntity>> =
            links.groupBy { it.scanId }
                .mapValues { (_, list) -> list.mapNotNull { tagById[it.tagId] } }
        val allRows = mergeInvoicePairs(scans, tagsByScan)
        val filtered = applyFilter(allRows, f)
        InboxUiState(
            sections = sectionByDay(filtered),
            selectedIds = sel,
            allTags = tags,
            filter = f,
            totalCount = allRows.size,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    fun setFilter(f: InboxFilter) { filter.value = f }

    @androidx.annotation.VisibleForTesting
    internal fun applyFilter(rows: List<InboxRow>, f: InboxFilter): List<InboxRow> = when (f) {
        is InboxFilter.All -> rows
        is InboxFilter.Untagged -> rows.filter { it.tags.isEmpty() }
        is InboxFilter.ByTag -> rows.filter { row -> row.tags.any { it.id == f.tagId } }
        is InboxFilter.UrlOnly -> rows.filter { row ->
            val t = row.scan.rawText.trim()
            t.startsWith("http://", true) || t.startsWith("https://", true)
        }
    }

    fun toggleSelection(id: UUID) {
        selected.value = selected.value.let { cur ->
            if (cur.contains(id)) cur - id else cur + id
        }
    }

    fun clearSelection() { selected.value = emptySet() }

    fun selectAll() {
        selected.value = state.value.sections
            .flatMap { it.rows }
            .map { it.scan.id }
            .toSet()
    }

    /** Map a row's primary scan id → every DB row tied to it (primary + merged
     *  + collapsed-duplicate left). Falls back to just [primary] for a plain row. */
    private fun expandedIds(primary: UUID): List<UUID> =
        state.value.sections.asSequence()
            .flatMap { it.rows.asSequence() }
            .firstOrNull { it.scan.id == primary }
            ?.allScanIds
            ?: listOf(primary)

    fun deleteSelected() = viewModelScope.launch {
        val all = selected.value.flatMap { expandedIds(it) }.toSet()
        all.forEach { scanRepo.delete(it) }
        selected.value = emptySet()
    }

    fun updateNote(id: UUID, note: String?) =
        viewModelScope.launch { scanRepo.updateNote(id, note) }

    fun delete(id: UUID) = viewModelScope.launch {
        expandedIds(id).forEach { scanRepo.delete(it) }
    }

    fun setPinned(id: UUID, pinned: Boolean) =
        viewModelScope.launch { scanRepo.setPinned(id, pinned) }

    fun setPaperInvoicePeriod(scanId: UUID, periodCode: String) = viewModelScope.launch {
        val json = """{"periodCode":"$periodCode","kind":"paper"}"""
        scanRepo.updateParsedData(scanId, json)
    }

    /** Replace tags of [scanId] with the given tag (null = 未分類). */
    fun setTagForScan(scanId: UUID, tagId: UUID?) = viewModelScope.launch {
        scanRepo.replaceTags(scanId, tagId, "INBOX_DETAIL_EDIT")
    }

    /**
     * Walk every saved scan, find ones that can be checked (e-invoice with date,
     * or paper invoice with a periodCode), fetch the lottery feed once, and
     * report all wins in a single pass. Same invoice-number+period only counted once.
     */
    fun bulkCheckLottery() {
        if (_bulkLottery.value.checking) return
        _bulkLottery.value = BulkLotteryResult(checking = true)
        viewModelScope.launch {
            val scans = scanRepo.observeAll().first()
            val parser = EInvoiceParser()
            data class Eligible(val numberWithDash: String, val periodCode: String, val isPaper: Boolean)
            val eligibles = mutableListOf<Eligible>()
            scans.forEach { s ->
                val left = parser.parseLeft(s.rawText)
                if (left != null) {
                    val parts = left.isoDate.split('-')
                    if (parts.size == 3) {
                        val gregYear = parts[0].toIntOrNull()
                        val month = parts[1].toIntOrNull()
                        if (gregYear != null && month != null) {
                            val periodCode = "%03d%02d".format(gregYear - 1911, (month + 1) / 2)
                            eligibles += Eligible(left.invoiceNumber, periodCode, false)
                        }
                    }
                    return@forEach
                }
                if (s.parsedData?.contains("\"kind\":\"paper\"") == true) {
                    val periodCode = Regex("""\"periodCode\":\"(\d{5})\"""")
                        .find(s.parsedData ?: "")?.groupValues?.get(1)
                    if (periodCode != null && s.rawText.length == 10) {
                        val numDashed = "${s.rawText.substring(0, 2)}-${s.rawText.substring(2)}"
                        eligibles += Eligible(numDashed, periodCode, true)
                    }
                }
            }
            val unique = eligibles.distinctBy { it.numberWithDash to it.periodCode }
            if (unique.isEmpty()) {
                _bulkLottery.value = BulkLotteryResult(
                    finished = true,
                    errorMessage = "沒有可對獎的發票（需要電子發票，或紙本發票要先選好期別）",
                )
                return@launch
            }
            val periodsResult = runCatching { lotteryService.fetchPeriods() }
            val periodList = periodsResult.getOrNull()
            if (periodList == null) {
                _bulkLottery.value = BulkLotteryResult(
                    finished = true,
                    totalEligible = unique.size,
                    errorMessage = "網路錯誤：${periodsResult.exceptionOrNull()?.message ?: "未知"}",
                )
                return@launch
            }
            val periodMap = periodList.associateBy { it.period }
            val wins = mutableListOf<BulkWin>()
            var totalNtd = 0L
            // Group user's invoices by their derived period so we can report
            // per-period coverage (helpful when XML doesn't have a period yet).
            val byPeriod = unique.groupBy { it.periodCode }
            val summary = byPeriod.map { (code, list) ->
                val xmlPeriod = periodMap[code]
                var winsInPeriod = 0
                if (xmlPeriod != null) {
                    list.forEach { e ->
                        val digits = e.numberWithDash.substringAfter('-').filter { it.isDigit() }
                        val ntd = matchInvoice(digits, xmlPeriod)
                        if (ntd > 0) {
                            wins += BulkWin(e.numberWithDash, e.periodCode, ntd, e.isPaper)
                            totalNtd += ntd
                            winsInPeriod++
                        }
                    }
                }
                PeriodCheckSummary(
                    periodCode = code,
                    invoiceCount = list.size,
                    xmlAvailable = xmlPeriod != null,
                    winCount = winsInPeriod,
                )
            }.sortedByDescending { it.periodCode }
            _bulkLottery.value = BulkLotteryResult(
                finished = true,
                totalEligible = unique.size,
                wins = wins.sortedByDescending { it.ntdWon },
                totalNtdWon = totalNtd,
                periodSummary = summary,
            )
        }
    }

    fun clearBulkLotteryResult() {
        _bulkLottery.value = BulkLotteryResult()
    }

    fun exportAllTo(uri: Uri, onDone: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching {
                val scans = scanRepo.observeAll().first()
                val links = scanTagDao.observeAll().first()
                val tags = tagDao.observeAll().first()
                val tagById = tags.associateBy { it.id }
                val rows = scans.map { s ->
                    val names = links.filter { it.scanId == s.id }
                        .mapNotNull { tagById[it.tagId]?.name }
                    ExportRow(s, names)
                }
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { exporter.writeTo(rows, it) }
                        ?: error("openOutputStream returned null")
                }
            }
            onDone(ok.isSuccess, ok.exceptionOrNull()?.message)
        }
    }

    private fun sectionByDay(rows: List<InboxRow>): List<DateSection> {
        val today = LocalDate.now()
        return rows.groupBy { LocalDate.ofInstant(it.scan.createdAt, ZoneId.systemDefault()) }
            .toSortedMap(compareByDescending { it })
            .map { (day, items) ->
                val label = when (day) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> "%d/%d".format(day.monthValue, day.dayOfMonth)
                }
                // Within each day, pinned receipts float above non-pinned;
                // both groups stay in createdAt-desc order.
                val sortedItems = items.sortedWith(
                    compareByDescending<InboxRow> { it.scan.pinned }
                        .thenByDescending { it.scan.createdAt },
                )
                DateSection(label, sortedItems)
            }
    }

    /**
     * Build inbox rows from raw scans. Two transformations happen here:
     *   1) The same physical receipt sometimes ends up scanned 2+ times. Collapse
     *      duplicate left-invoice scans (same invoice number within ±5 min) into the
     *      earliest one. The collapsed extras are hidden from inbox.
     *   2) Right-QR scans within ±5 min of a kept left invoice are attached to it as
     *      merged items, then hidden. Right items from multiple right-QR scans are
     *      deduplicated by name.
     * Scans arrive in reverse-chronological order from the DAO.
     */
    @androidx.annotation.VisibleForTesting
    internal fun mergeInvoicePairs(
        scans: List<ScanEntity>,
        tagsByScan: Map<UUID, List<TagEntity>>,
    ): List<InboxRow> {
        val parser = EInvoiceParser()
        // Tight window: right QR has no invoice number, so the only safe auto-pair
        // is "scanned essentially together". Wider windows risk merging unrelated
        // receipts that happen to be scanned in the same minute. For deliberate
        // grouping, the user has 發票模式 (sessionId).
        val windowMs = 10_000L
        val consumed = mutableSetOf<UUID>()

        // Pre-pass 0: explicit invoice sessions. Scans sharing a non-null
        // sessionId are one logical record. Pick the scan with a
        // parseable left QR as the "primary"; otherwise the earliest one.
        val sessionRows = mutableListOf<InboxRow>()
        scans
            .filter { it.sessionId != null }
            .groupBy { it.sessionId!! }
            .forEach { (_, group) ->
                val primary = group.firstOrNull { parser.parseLeft(it.rawText) != null }
                    ?: group.minBy { it.createdAt }
                val rights = group
                    .filter { it.rawText.startsWith("**") && parser.parseRightItems(it.rawText).isNotEmpty() }
                    .filter { it.id != primary.id }
                val others = group
                    .filter { it.id != primary.id && it !in rights }
                val mergedItems = rights
                    .flatMap { parser.parseRightItems(it.rawText) }
                    .distinctBy { it.name }
                // Mark every member of this session (including primary) as consumed
                // so the second pass doesn't render the primary again from its rawText.
                group.forEach { consumed += it.id }
                sessionRows += InboxRow(
                    scan = primary,
                    tags = tagsByScan[primary.id].orEmpty(),
                    mergedRightScans = rights,
                    mergedRightItems = mergedItems,
                    mergedOtherScans = others,
                    allScanIds = group.map { it.id },
                )
            }

        // First pass: for each invoice number, keep only the earliest left-QR scan;
        // mark the rest as consumed (hidden from inbox). Skip scans that already
        // belong to an explicit session (handled above).
        val leftWithInvoice = scans
            .filter { it.sessionId == null }
            .mapNotNull { s ->
                parser.parseLeft(s.rawText)?.let { inv -> s to inv }
            }
        // Track collapsed duplicate-left scans per primary so 整張 delete can take
        // them out too (otherwise they'd remain orphaned in the DB after delete).
        val duplicateLeftByPrimary = mutableMapOf<UUID, List<UUID>>()
        leftWithInvoice
            .groupBy { it.second.invoiceNumber }
            .forEach { (_, group) ->
                if (group.size > 1) {
                    val earliest = group.minBy { it.first.createdAt }
                    val dupIds = group
                        .filter { it.first.id != earliest.first.id }
                        .map { it.first.id }
                    dupIds.forEach { consumed += it }
                    duplicateLeftByPrimary[earliest.first.id] = dupIds
                }
            }

        val rightCandidates = scans.filter { s ->
            s.sessionId == null &&
                s.rawText.startsWith("**") &&
                parser.parseRightItems(s.rawText).isNotEmpty()
        }
        // Barcode scans that decode as Taiwan e-invoice 1D barcodes (15-char fmt).
        // Strong identifier: invoice number — match by content, ignore time window.
        val barcodeByInvoiceNumber = scans
            .filter { it.sessionId == null }
            .mapNotNull { s ->
                parser.parseBarcodeInvoiceNumber(s.rawText)?.let { num -> s to num }
            }
            .groupBy({ it.second }, { it.first })

        // Pre-pass: for each kept left invoice, claim its right-QR mates and remember
        // them in a map. Done BEFORE the row-building iteration so order doesn't matter.
        val matesPerLeft = mutableMapOf<UUID, List<ScanEntity>>()
        for ((left, invoice) in leftWithInvoice) {
            if (left.id in consumed) continue
            val leftMs = left.createdAt.toEpochMilli()
            val rightMates = rightCandidates.filter { right ->
                right.id !in consumed &&
                    kotlin.math.abs(right.createdAt.toEpochMilli() - leftMs) <= windowMs
            }
            // Barcode mates: same invoice number, no time check.
            val barcodeMates = barcodeByInvoiceNumber[invoice.invoiceNumber].orEmpty()
                .filter { it.id !in consumed }
            val mates = rightMates + barcodeMates
            mates.forEach { consumed += it.id }
            matesPerLeft[left.id] = mates
        }

        val rows = mutableListOf<InboxRow>()
        // Insert session-derived rows first so they sort by their primary scan's time.
        rows.addAll(sessionRows)
        for (scan in scans) {
            if (scan.id in consumed) continue
            val asLeft = parser.parseLeft(scan.rawText)
            if (asLeft != null) {
                val mates = matesPerLeft[scan.id].orEmpty()
                val mergedItemsDistinct = mates
                    .flatMap { parser.parseRightItems(it.rawText) }
                    .distinctBy { it.name }
                val all = listOf(scan.id) +
                    mates.map { it.id } +
                    duplicateLeftByPrimary[scan.id].orEmpty()
                rows += InboxRow(
                    scan = scan,
                    tags = tagsByScan[scan.id].orEmpty(),
                    mergedRightScans = mates,
                    mergedRightItems = mergedItemsDistinct,
                    allScanIds = all,
                )
            } else {
                rows += InboxRow(scan = scan, tags = tagsByScan[scan.id].orEmpty())
            }
        }

        // Final pass: collapse rows whose primary left QR decodes to the SAME
        // invoice number. This catches the cross-session case (A scanned in batch
        // X then re-scanned later in batch Y) that earlier passes can't see —
        // each batch's session group looked fine on its own, but together they're
        // duplicates of one physical receipt. Keep earliest, fold the rest in.
        val collapsed = mutableListOf<InboxRow>()
        val seen = mutableSetOf<UUID>()
        // Extract invoice number from a left-QR primary, a barcode primary, or
        // a paper-invoice OCR primary (kind=paper) so all three forms collapse
        // when they happen to be the same physical receipt scanned twice.
        fun invoiceOf(row: InboxRow): String? {
            parser.parseLeft(row.scan.rawText)?.invoiceNumber?.let { return it }
            parser.parseBarcodeInvoiceNumber(row.scan.rawText)?.let { return it }
            // Paper invoice: rawText is "AB12345678" (10 chars), parsedData has
            // kind=paper. Use the dashed form so it can't accidentally collide
            // with a 10-char string in some other scan.
            if (row.scan.parsedData?.contains("\"kind\":\"paper\"") == true &&
                row.scan.rawText.length == 10
            ) {
                val r = row.scan.rawText
                return "${r.substring(0, 2)}-${r.substring(2)}"
            }
            return null
        }
        val rowsByInvoice = rows.groupBy { invoiceOf(it) }
        for (row in rows) {
            if (row.scan.id in seen) continue
            val invoiceNum = invoiceOf(row)
            if (invoiceNum == null) {
                collapsed += row
                seen += row.scan.id
                continue
            }
            val group = rowsByInvoice[invoiceNum].orEmpty()
            if (group.size == 1) {
                collapsed += row
                seen += row.scan.id
                continue
            }
            // Pick the row with the richest data as primary: left QR > barcode-only.
            // Within the same richness tier, take the earliest createdAt.
            val primary = group
                .sortedWith(
                    compareByDescending<InboxRow> { parser.parseLeft(it.scan.rawText) != null }
                        .thenBy { it.scan.createdAt },
                )
                .first()
            val others = group.filter { it.scan.id != primary.scan.id }
            val mergedItems = (primary.mergedRightItems +
                others.flatMap { it.mergedRightItems }).distinctBy { it.name }
            val mergedRights = primary.mergedRightScans + others.flatMap { it.mergedRightScans }
            val mergedOthers = primary.mergedOtherScans +
                others.flatMap { listOf(it.scan) + it.mergedOtherScans }
            val allIds = (primary.allScanIds + others.flatMap { it.allScanIds }).distinct()
            collapsed += primary.copy(
                mergedRightScans = mergedRights,
                mergedRightItems = mergedItems,
                mergedOtherScans = mergedOthers,
                allScanIds = allIds,
            )
            group.forEach { seen += it.scan.id }
        }

        // Sort merged result by primary scan's createdAt desc (across day buckets done later).
        return collapsed.sortedByDescending { it.scan.createdAt }
    }
}
