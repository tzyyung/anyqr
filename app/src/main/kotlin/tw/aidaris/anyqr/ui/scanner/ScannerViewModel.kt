package tw.aidaris.anyqr.ui.scanner

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.db.TagEntity
import tw.aidaris.anyqr.data.decode.BarcodeInput
import tw.aidaris.anyqr.data.decode.EInvoiceParser
import tw.aidaris.anyqr.data.decode.ImageScanner
import tw.aidaris.anyqr.data.decode.InvoiceOcrService
import tw.aidaris.anyqr.data.decode.ParsedType
import tw.aidaris.anyqr.data.decode.ScanFormat
import tw.aidaris.anyqr.data.decode.ScanDecoder
import tw.aidaris.anyqr.data.files.ScanImageStore
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.SellerRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class ScanBox(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val label: String,
)

/** Words/substrings that often appear on receipts but never as a store name.
 *  Tested as substring match — keep entries unambiguous. Generic words like
 *  "公司" / "店家" / "發票" deliberately omitted because real store names
 *  legitimately contain them ("XX股份有限公司", "真心店家"). */
private val storeNameBlacklist = setOf(
    "電子發票", "電子發票證明聯", "證明聯", "統一發票",
    "收據", "明細", "副本", "備份聯", "存根聯", "更正",
    "感謝光臨", "歡迎光臨", "謝謝光臨", "歡迎再度光臨",
    "統編",
)

/** Substrings that strongly suggest the line is a *labelled value* (店名：XXX). */
private val storeNameLabels = listOf("店名", "商店名稱", "公司名稱", "商家名稱", "商家")

private val labelledStoreNameRegex = Regex(
    """(?:${storeNameLabels.joinToString("|")})\s*[:：]\s*(.+)"""
)

/** Best-guess store-name candidate from raw OCR text.
 *
 *  Strategy (per real-world receipts the user has shown):
 *    1. Top-of-receipt is the canonical brand line — try the first 5 non-blank
 *       lines first, returning the first one that is plausibly a store name
 *       (not in the receipt-vocabulary blacklist, not mostly digits, not
 *       address-shaped). Allows digits/dashes so "7-ELEVEN" / "85°C" etc work.
 *    2. Fallback — a labelled "店名：XXX" / "公司名稱：XXX" line anywhere.
 *
 *  Returns null if nothing plausible — caller leaves seller unnamed.
 */
internal fun extractStoreName(rawText: String): String? {
    if (rawText.isBlank()) return null
    val lines = rawText.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()

    // 1. Labelled match — strongest signal, check first. Otherwise top-of-receipt
    //    pass below would happily return the labelled line uncleaned ("店名：XXX").
    for (line in lines) {
        val v = labelledStoreNameRegex.find(line)?.groupValues?.get(1)?.trim()
            ?.trimEnd('。', '，', '．') ?: continue
        if (v.length in 2..30 && !looksLikeNumberOrAddressOrDate(v) && v !in storeNameBlacklist) {
            return v
        }
    }

    // 2. Top-of-receipt fallback.
    for ((idx, line) in lines.withIndex()) {
        if (idx >= 5) break
        val cleaned = line.replace(Regex("""\s+"""), "")
        if (cleaned.length !in 2..30) continue
        if (cleaned in storeNameBlacklist) continue
        if (storeNameBlacklist.any { cleaned.contains(it) }) continue
        // Lines containing a label like "店名：" should never be picked here either —
        // they carry their value in the labelled-match pass above; if that pass
        // rejected it, we shouldn't accept the prefixed form here.
        if (storeNameLabels.any { cleaned.contains(it) }) continue
        if (looksLikeNumberOrAddressOrDate(cleaned)) continue
        // Need at least one alphabetic / CJK character so "***" or "12,345" don't
        // sneak through. "85°C" passes because 'C' is a letter.
        if (!cleaned.any { it.isLetter() || it in '一'..'鿿' }) continue
        return cleaned
    }
    return null
}

private fun looksLikeNumberOrAddressOrDate(s: String): Boolean {
    if (s.isEmpty()) return false
    val digitRatio = s.count { it.isDigit() }.toFloat() / s.length
    if (digitRatio > 0.5) return true
    // 路/街/巷/弄/號/樓 with digits → address.
    val addressTokens = setOf('路', '街', '巷', '弄', '號', '樓')
    if (addressTokens.any { s.contains(it) } && s.any { it.isDigit() }) return true
    // 年/月/期 with digits → "114年09-10月" / "民國 114 年" / 期別 codes.
    val dateTokens = setOf('年', '月', '期')
    if (dateTokens.any { s.contains(it) } && s.any { it.isDigit() }) return true
    return false
}

data class ScannerUiState(
    val tags: List<TagEntity> = emptyList(),
    /** Scans waiting to be batched + tagged via a chip tap. Empty = no batch in progress. */
    val pendingScanIds: List<UUID> = emptyList(),
    val pendingCount: Int = 0,
    /**
     * `true` when the user pressed [+繼續累積] — camera unblocked, more scans
     * append to the current batch silently. Reset to `false` whenever a new scan
     * arrives (so chips reappear) or the batch is closed.
     */
    val accumulating: Boolean = false,
    val todayCount: Int = 0,
    val lastRawText: String? = null,
    val lastFlashAt: Long = 0L,
    /** Recent successful-scan boxes in PreviewView pixel coords. Cleared after ~1.5s
     *  by [ScannerScreen]'s LaunchedEffect on lastFlashAt. */
    val lastBoxes: List<ScanBox> = emptyList(),
    val message: String? = null,
    val ocrMode: Boolean = false,
    /** First invoice number captured in this OCR batch — for status display. */
    val ocrBatchNumber: String? = null,
    /** Period code (e.g. "11406") captured in this OCR batch. */
    val ocrBatchPeriodCode: String? = null,
    /** Computed completeness of the current pending batch — drives banner + chip highlight. */
    val completeness: BatchCompleteness = BatchCompleteness(CompletenessStatus.EMPTY, ""),
    /** nanoTime stamp emitted every time completeness flips to COMPLETE.
     *  Screen reads this as a one-shot trigger for haptic / sound feedback. */
    val completionPing: Long = 0L,
    /** Milliseconds remaining of the post-batch cooldown (camera ingestion paused). 0 = not active. */
    val cooldownRemainingMs: Long = 0L,
    /** Total cooldown duration that started this run (for UI progress). */
    val cooldownTotalMs: Long = 0L,
    /** nanoTime stamp emitted whenever a scan is dropped because it's a duplicate
     *  (already in pending batch, or recently ingested across batches). UI shows a
     *  brief "已掃過" notice so the user knows it wasn't ignored silently. */
    val duplicateNoticeAt: Long = 0L,
    /** nanoTime stamp emitted when a right-QR ingest is dropped because the batch
     *  has no invoice-number anchor (left QR / barcode). UI shows a one-shot
     *  banner asking the user to scan the invoice-number side first. */
    val needsInvoiceAnchorAt: Long = 0L,
    /** Set when the just-tagged batch contained a URL — prompts the user to open it.
     *  Cleared when user picks 是 or 否. */
    val pendingUrlOpen: String? = null,
    /** Set when an e-invoice scan landed with an unknown seller. The screen reads
     *  this as a one-shot trigger to ask ScannerController for one OCR frame and
     *  hand the text back via [submitSellerOcrText]. */
    val pendingSellerLookup: PendingSellerLookup? = null,
    /** Per-component flags for the in-flight e-invoice batch. Drives the small
     *  status panel showing which of the 3 codes (左 QR / 右 QR / 條碼) have
     *  landed. All three null when batch isn't an e-invoice. */
    val eInvoice: EInvoiceComponents? = null,
)

data class EInvoiceComponents(
    val hasLeftQr: Boolean,
    val hasRightQr: Boolean,
    val hasBarcode: Boolean,
    /** True when right QR was detected but carries no items (POS uploaded
     *  details to 財政部 server only — common with 7-11). Counts as scanned
     *  for completeness purposes since the user has done all they can. */
    val rightQrIsEmpty: Boolean = false,
)

data class PendingSellerLookup(val taxId: String, val triggeredAt: Long)

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val decoder: ScanDecoder,
    private val scanRepo: ScanRepository,
    tagRepo: TagRepository,
    private val imageStore: ScanImageStore,
    private val imageScanner: ImageScanner,
    private val invoiceOcr: InvoiceOcrService,
    private val eInvoiceParser: EInvoiceParser,
    private val sellerRepo: SellerRepository,
    private val settings: SettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    /** Dedupe keys already seen in the current pending batch.
     *  E-invoice scans (left QR / barcode / right QR) all map to a stable
     *  identity-based key so misreads of the slim 1D barcode (which sometimes
     *  decodes to a slightly different string each frame) don't pile up. */
    private val pendingSeenRaws = mutableSetOf<String>()
    /** Raw texts of every scan in the current pending batch — used to surface a
     *  URL-open prompt after tag is pressed. */
    private val pendingBatchRaws = mutableListOf<String>()

    /** True if this batch has seen an empty right-QR (`**` with no items). 7-11
     *  and similar POS print this — actual item data is uploaded to 財政部
     *  server separately. We don't insert it into DB (no info to keep) but we
     *  remember it so the component status panel can mark right QR as seen. */
    private var sawEmptyRightInBatch: Boolean = false


    /** Invoice numbers (10-char dashless form) we've already confirmed against
     *  DB this app session. Hits skip the existsByInvoiceNumber call entirely.
     *  Bounded LRU prevents unbounded growth over a long session. */
    private val sessionInvoiceCache = android.util.LruCache<String, Boolean>(500)

    /** dedupeKey -> last ingest time (ms). Survives across batches so the camera
     *  doesn't keep re-saving whatever's still in front of it after cooldown.
     *  Window-based GC keeps the map bounded. */
    private val recentIngestedAt = mutableMapOf<String, Long>()
    private val crossBatchDedupeWindowMs = 30_000L

    private fun dedupeKey(raw: String): String {
        eInvoiceParser.parseLeft(raw)?.let { return "left:${it.invoiceNumber}" }
        eInvoiceParser.parseBarcodeInvoiceNumber(raw)?.let { return "barcode:$it" }
        // Right QR doesn't carry an invoice number, but its content varies very
        // little once stable (just the trailing items). Keep raw as the key.
        return "raw:$raw"
    }

    /** Strip "left:" / "barcode:" prefix and the dash from an invoice-shaped
     *  dedupe key, returning the 10-char dashless invoice number. Null if the
     *  key isn't an invoice (e.g. raw URL / generic QR). */
    private fun invoice10FromKey(key: String): String? {
        val invoiceWithDash = when {
            key.startsWith("left:") -> key.removePrefix("left:")
            key.startsWith("barcode:") -> key.removePrefix("barcode:")
            else -> return null
        }
        // "AB-12345678" → "AB12345678"
        return invoiceWithDash.replace("-", "").takeIf { it.length == 10 }
    }

    /** Human-readable label for the badge above each bounding box during scan. */
    private fun typeLabel(input: BarcodeInput): String {
        val raw = input.rawText
        if (eInvoiceParser.parseLeft(raw) != null) return "電子發票 左 QR"
        if (raw.startsWith("**") && !eInvoiceParser.isEmptyRightQr(raw)) return "電子發票 右 QR"
        if (eInvoiceParser.parseBarcodeInvoiceNumber(raw) != null) return "電子發票 條碼"

        val format = when (input.format) {
            ScanDecoder.FORMAT_QR_CODE -> "QR"
            ScanDecoder.FORMAT_AZTEC -> "Aztec"
            ScanDecoder.FORMAT_CODE_128 -> "CODE128"
            ScanDecoder.FORMAT_CODE_39 -> "CODE39"
            ScanDecoder.FORMAT_CODE_93 -> "CODE93"
            ScanDecoder.FORMAT_CODABAR -> "Codabar"
            ScanDecoder.FORMAT_DATA_MATRIX -> "Data Matrix"
            ScanDecoder.FORMAT_EAN_13 -> "EAN-13"
            ScanDecoder.FORMAT_EAN_8 -> "EAN-8"
            ScanDecoder.FORMAT_ITF -> "ITF"
            ScanDecoder.FORMAT_PDF417 -> "PDF417"
            ScanDecoder.FORMAT_UPC_A -> "UPC-A"
            ScanDecoder.FORMAT_UPC_E -> "UPC-E"
            else -> "條碼"
        }
        val parsed = when (input.structured) {
            is BarcodeInput.Structured.Url -> "連結"
            is BarcodeInput.Structured.Email -> "電子郵件"
            is BarcodeInput.Structured.Phone -> "電話"
            is BarcodeInput.Structured.Wifi -> "WiFi"
            is BarcodeInput.Structured.Geo -> "地點"
            is BarcodeInput.Structured.VCard -> "名片"
            null -> {
                // Fall back: detect URL-shaped text not caught by ML Kit's structured types
                val t = raw.trim()
                if (t.startsWith("http://", true) || t.startsWith("https://", true)) "連結"
                else null
            }
        }
        return if (parsed != null) "$format · $parsed" else format
    }

    /** True if the in-flight batch already contains a left QR — only the left
     *  QR carries the invoice number now (we don't ingest CODE_39 barcodes). */
    private fun batchHasInvoiceAnchor(): Boolean = pendingBatchRaws.any { raw ->
        eInvoiceParser.parseLeft(raw) != null
    }

    /** True for ML Kit 1D barcode formats (CODE_*, EAN_*, ITF, UPC_*, CODABAR). */
    private fun isOneDBarcode(format: Int): Boolean = when (format) {
        ScanDecoder.FORMAT_CODE_128,
        ScanDecoder.FORMAT_CODE_39,
        ScanDecoder.FORMAT_CODE_93,
        ScanDecoder.FORMAT_CODABAR,
        ScanDecoder.FORMAT_EAN_13,
        ScanDecoder.FORMAT_EAN_8,
        ScanDecoder.FORMAT_ITF,
        ScanDecoder.FORMAT_UPC_A,
        ScanDecoder.FORMAT_UPC_E,
        -> true
        else -> false
    }

    /** Format-specific length / shape sanity for 1D barcodes. ML Kit can return
     *  partial reads that pass its internal decoder but obviously can't be a
     *  real product code (e.g. 9-digit "011187713" — half of an EAN-13).
     *  Returns true if the read looks legitimate for its format. */
    private fun isValidOneDRead(format: Int, raw: String): Boolean {
        val len = raw.length
        val allDigits = raw.all { it.isDigit() }
        return when (format) {
            // Fixed-length numeric formats.
            ScanDecoder.FORMAT_EAN_13 -> len == 13 && allDigits
            ScanDecoder.FORMAT_EAN_8 -> len == 8 && allDigits
            ScanDecoder.FORMAT_UPC_A -> len == 12 && allDigits
            ScanDecoder.FORMAT_UPC_E -> (len == 6 || len == 8) && allDigits
            // ITF is interleaved 2-of-5: must be even-length numeric ≥ 6.
            ScanDecoder.FORMAT_ITF -> len >= 6 && len % 2 == 0 && allDigits
            // CODE_39 specifically validated upstream against the invoice form.
            // CODE_128 / CODE_93 / CODABAR are variable; trust ML Kit but reject
            // suspiciously short numeric-only reads (< 6 chars).
            ScanDecoder.FORMAT_CODE_128,
            ScanDecoder.FORMAT_CODE_93,
            ScanDecoder.FORMAT_CODABAR,
            -> !(len < 6 && allDigits)
            else -> true
        }
    }

    private fun isRecentlyIngested(key: String): Boolean {
        val now = System.currentTimeMillis()
        val cutoff = now - crossBatchDedupeWindowMs
        recentIngestedAt.entries.removeAll { it.value < cutoff }
        return (recentIngestedAt[key] ?: 0L) > cutoff
    }

    private fun markIngested(key: String) {
        recentIngestedAt[key] = System.currentTimeMillis()
    }

    /** Recompute completeness from the current pending scan ids. */
    private suspend fun recomputeCompleteness() {
        val ids = _state.value.pendingScanIds
        val scans = ids.mapNotNull { scanRepo.byId(it) }
        var c = BatchCompletenessAnalyzer.analyze(scans)
        val wasComplete = _state.value.completeness.status == CompletenessStatus.COMPLETE
        // Per-component status for the e-invoice indicator panel. Show panel
        // only if the batch contains at least one e-invoice piece.
        val hasLeft = scans.any { eInvoiceParser.parseLeft(it.rawText) != null }
        val hasRightWithItems = scans.any {
            it.rawText.startsWith("**") &&
                eInvoiceParser.parseRightItems(it.rawText).isNotEmpty()
        }
        val hasRight = hasRightWithItems || sawEmptyRightInBatch
        val components = if (hasLeft || hasRight)
            EInvoiceComponents(
                hasLeftQr = hasLeft,
                hasRightQr = hasRight,
                hasBarcode = false,  // we no longer scan barcodes
                rightQrIsEmpty = !hasRightWithItems && sawEmptyRightInBatch,
            )
        else null
        // Override: if analyzer says PARTIAL only because no right QR but we
        // saw an empty `**` (7-11 etc), upgrade to COMPLETE — the user has
        // actually scanned everything that exists.
        if (hasLeft && !hasRightWithItems && sawEmptyRightInBatch &&
            c.status == CompletenessStatus.PARTIAL
        ) {
            c = c.copy(
                status = CompletenessStatus.COMPLETE,
                label = c.label.replace("· 建議掃右 QR", "(右 QR 為空)"),
                progress = 1f,
                suggestedTagName = "發票",
            )
        }
        _state.value = _state.value.copy(completeness = c, eInvoice = components)
        if (!wasComplete && c.status == CompletenessStatus.COMPLETE && scans.isNotEmpty()) {
            _state.value = _state.value.copy(completionPing = System.nanoTime())
        }
    }

    val hapticOnComplete: kotlinx.coroutines.flow.StateFlow<Boolean> =
        settings.hapticOnCompleteFlow.stateIn(
            viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false,
        )
    val soundOnComplete: kotlinx.coroutines.flow.StateFlow<Boolean> =
        settings.soundOnCompleteFlow.stateIn(
            viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false,
        )
    private val postBatchCooldownSeconds: StateFlow<Int> =
        settings.postBatchCooldownSecondsFlow.stateIn(
            viewModelScope, SharingStarted.Eagerly, 2,
        )

    private var cooldownJob: Job? = null

    private fun startCooldownIfNeeded() {
        val seconds = postBatchCooldownSeconds.value
        cooldownJob?.cancel()
        if (seconds <= 0) {
            if (_state.value.cooldownRemainingMs != 0L) {
                _state.value = _state.value.copy(cooldownRemainingMs = 0L, cooldownTotalMs = 0L)
            }
            return
        }
        val totalMs = seconds * 1000L
        _state.value = _state.value.copy(cooldownRemainingMs = totalMs, cooldownTotalMs = totalMs)
        cooldownJob = viewModelScope.launch {
            delay(totalMs)
            _state.value = _state.value.copy(cooldownRemainingMs = 0L, cooldownTotalMs = 0L)
        }
    }

    private fun inCooldown(): Boolean = _state.value.cooldownRemainingMs > 0L

    /** Long-running collect on tag changes. Held as a property so tests can
     *  cancel it before closing their in-memory db, otherwise Room's IO
     *  threads keep emitting into a closed connection pool and Robolectric
     *  flakes between runs. */
    private val tagsCollectJob: Job = viewModelScope.launch {
        tagRepo.observeAll().collect { tags ->
            _state.value = _state.value.copy(tags = tags)
        }
    }

    /** Test-only: cancel every coroutine started by this VM AND wait for them
     *  to actually finish before returning, so the surrounding test can close
     *  its db without racing Room IO. cancel() alone is async — Room may still
     *  be in the middle of a query when the test tries to close the connection
     *  pool, which causes intermittent SQLiteConnectionPool / temp-dir-cleanup
     *  failures depending on test ordering. */
    @androidx.annotation.VisibleForTesting
    suspend fun closeForTest() {
        tagsCollectJob.cancelAndJoin()
        cooldownJob?.cancelAndJoin()
    }

    /** Called by the controller for every frame that decoded any barcodes. */
    fun onBarcodes(detected: List<DetectedBarcode>) {
        if (detected.isEmpty()) return
        // Ingest every novel raw text in this frame. Until the user explicitly
        // commits the batch (chip / 略過), all novel scans belong to the same
        // logical record. This is what makes 3-code receipts (left QR + right QR
        // + 1D barcode) all land in one batch, even when ML Kit decodes them
        // across different frames.
        detected.forEach { ingest(it) }
    }

    /** Serializes ingest path so two scans (e.g. left QR + right QR in same
     *  frame) don't interleave their suspending DB checks. Without this, a
     *  right QR could see a still-pending left QR's optimistic anchor, slip
     *  through the anchor gate, and end up alone in pending after the left
     *  QR's DB dedupe rejects it. */
    private val ingestMutex = Mutex()

    private fun ingest(detected: DetectedBarcode) {
        viewModelScope.launch {
            ingestMutex.withLock { ingestSerial(detected) }
        }
    }

    private suspend fun ingestSerial(detected: DetectedBarcode) {
        if (inCooldown()) return
        val raw = detected.input.rawText
        if (eInvoiceParser.isEmptyRightQr(raw)) {
            // 7-11 / similar POS print a marker-only `**` right QR. We don't
            // store it (no useful data) but flag it so the status panel still
            // shows "✓ 右QR (空)" — otherwise users wonder why the right QR
            // they clearly aimed at never registers.
            if (!sawEmptyRightInBatch) {
                sawEmptyRightInBatch = true
                recomputeCompleteness()
            }
            return
        }
        // CODE_39: drop entirely.
        if (detected.input.format == ScanDecoder.FORMAT_CODE_39) return
        // Format-specific length / shape sanity for other 1D barcodes.
        if (isOneDBarcode(detected.input.format) &&
            !isValidOneDRead(detected.input.format, raw)) return
        // Reject stray 1D when batch is e-invoice.
        if (isOneDBarcode(detected.input.format) &&
            eInvoiceParser.parseBarcodeInvoiceNumber(raw) == null &&
            batchHasInvoiceAnchor()
        ) return
        // Right QR without anchor: reject. existsByRawText decides whether
        // it's a "已掃過" or "請先掃號碼面" message.
        val isRightQr = raw.startsWith("**") && eInvoiceParser.parseRightItems(raw).isNotEmpty()
        if (isRightQr && !batchHasInvoiceAnchor()) {
            if (scanRepo.existsByRawText(raw)) {
                _state.value = _state.value.copy(duplicateNoticeAt = System.nanoTime())
            } else {
                _state.value = _state.value.copy(needsInvoiceAnchorAt = System.nanoTime())
            }
            return
        }
        val key = dedupeKey(raw)
        if (key in pendingSeenRaws) return
        if (isRecentlyIngested(key)) {
            _state.value = _state.value.copy(duplicateNoticeAt = System.nanoTime())
            return
        }

        // For e-invoice scans, check this session's LRU cache first; if hit,
        // skip the DB call entirely. On miss, run DB existsByInvoiceNumber and
        // populate the cache (whether duplicate or not — both outcomes mean
        // we know the answer for this number from now on).
        val invoice10 = invoice10FromKey(key)
        val isLeftQr = key.startsWith("left:")
        if (invoice10 != null && sessionInvoiceCache.get(invoice10) == true) {
            // Cached as already-existing in DB. Allow left QR to upgrade if we
            // know it was barcode-only — but only via DB (cache doesn't track
            // type). Worth a single DB call only in this rare upgrade path.
            if (isLeftQr && !scanRepo.existsLeftQrByInvoiceNumber(invoice10)) {
                // upgrade allowed; fall through to insert
            } else {
                _state.value = _state.value.copy(duplicateNoticeAt = System.nanoTime())
                return
            }
        } else if (invoice10 != null) {
            val shouldDedupe = when {
                !scanRepo.existsByInvoiceNumber(invoice10) -> false
                isLeftQr && !scanRepo.existsLeftQrByInvoiceNumber(invoice10) -> false
                else -> true
            }
            if (shouldDedupe) {
                sessionInvoiceCache.put(invoice10, true)
                _state.value = _state.value.copy(duplicateNoticeAt = System.nanoTime())
                return
            }
        }

        // All checks passed — commit to insert path.
        pendingSeenRaws += key
        pendingBatchRaws += raw
        markIngested(key)
        val scan = makeScanEntity(detected.input, imageUri = null)
        scanRepo.insert(scan)
        if (invoice10 != null) sessionInvoiceCache.put(invoice10, true)
        val flashAt = System.nanoTime()
        val viewBox = detected.viewBox
        val newBoxes = if (viewBox != null) {
            _state.value.lastBoxes + ScanBox(
                viewBox.left, viewBox.top, viewBox.right, viewBox.bottom,
                label = typeLabel(detected.input),
            )
        } else _state.value.lastBoxes
        _state.value = _state.value.copy(
            pendingScanIds = _state.value.pendingScanIds + scan.id,
            pendingCount = _state.value.pendingCount + 1,
            accumulating = false,
            lastRawText = raw,
            lastFlashAt = flashAt,
            lastBoxes = newBoxes,
            todayCount = _state.value.todayCount + 1,
        )
        recomputeCompleteness()
        maybeTriggerSellerLookup(raw)
    }

    /** If [raw] is an e-invoice left QR with a seller we don't have a name for yet,
     *  flag the screen to do a one-shot OCR so we can suggest a name. */
    private suspend fun maybeTriggerSellerLookup(raw: String) {
        val invoice = eInvoiceParser.parseLeft(raw) ?: return
        val taxId = invoice.sellerTaxId
        val existing = sellerRepo.byTaxId(taxId)
        if (existing?.name?.isNotBlank() == true) return  // custom name already exists
        _state.value = _state.value.copy(
            pendingSellerLookup = PendingSellerLookup(taxId, System.nanoTime())
        )
    }

    /** Called from the screen after a one-shot OCR completes. Parses a candidate
     *  store name out of [text] and saves it as the seller name *if no custom
     *  name has been set in the meantime*. */
    fun submitSellerOcrText(taxId: String, text: String) {
        val candidate = extractStoreName(text) ?: return
        viewModelScope.launch {
            sellerRepo.suggestNameIfAbsent(taxId, candidate)
        }
    }

    fun consumeSellerLookup() {
        if (_state.value.pendingSellerLookup != null) {
            _state.value = _state.value.copy(pendingSellerLookup = null)
        }
    }

    fun onPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            uris.forEach { uri ->
                val storedUri = runCatching { imageStore.importImage(uri) }.getOrNull()
                val barcodes = imageScanner.scan(uri)
                if (barcodes.isNotEmpty()) {
                    // Sort so left QRs / barcodes (carry invoice number) ingest
                    // before right QRs — otherwise picking a right-QR image first
                    // would be rejected by the anchor rule even when a left-QR
                    // image is in the same selection.
                    val sortedBarcodes = barcodes.sortedBy { input ->
                        when {
                            eInvoiceParser.parseLeft(input.rawText) != null -> 0
                            eInvoiceParser.parseBarcodeInvoiceNumber(input.rawText) != null -> 1
                            else -> 2
                        }
                    }
                    sortedBarcodes.forEach { input ->
                        // Same as live scan: drop CODE_39 entirely.
                        if (input.format == ScanDecoder.FORMAT_CODE_39) return@forEach
                        // Apply the same right-without-anchor rule as live scan
                        // so picking only a right-QR image doesn't create an
                        // orphan right-only batch.
                        val isRightQr = input.rawText.startsWith("**") &&
                            eInvoiceParser.parseRightItems(input.rawText).isNotEmpty()
                        if (isRightQr && !batchHasInvoiceAnchor()) return@forEach
                        val key = dedupeKey(input.rawText)
                        if (key in pendingSeenRaws) return@forEach
                        if (isRecentlyIngested(key)) return@forEach
                        val scan = makeScanEntity(input, imageUri = storedUri)
                        scanRepo.insert(scan)
                        pendingSeenRaws += key
                        pendingBatchRaws += input.rawText
                        markIngested(key)
                        _state.value = _state.value.copy(
                            pendingScanIds = _state.value.pendingScanIds + scan.id,
                            pendingCount = _state.value.pendingCount + 1,
                            accumulating = false,
                            lastRawText = scan.rawText,
                            todayCount = _state.value.todayCount + 1,
                        )
                    }
                    successCount++
                    return@forEach
                }
                // No QR / barcode in this image — try OCR for paper invoice numbers.
                val invoiceNumbers = invoiceOcr.extractInvoiceNumbers(uri)
                invoiceNumbers.forEach { number ->
                    val key = "raw:$number"
                    if (key in pendingSeenRaws) return@forEach
                    if (isRecentlyIngested(key)) return@forEach
                    pendingSeenRaws += key
                    markIngested(key)
                    val scan = ScanEntity(
                        id = UUID.randomUUID(),
                        rawText = number,
                        format = ScanFormat.UNKNOWN.name,
                        parsedType = ParsedType.TEXT.name,
                        parsedData = null,
                        note = null,
                        imageUri = storedUri,
                        pinned = false,
                        createdAt = Instant.now(),
                        sessionId = null,
                    )
                    scanRepo.insert(scan)
                    _state.value = _state.value.copy(
                        pendingScanIds = _state.value.pendingScanIds + scan.id,
                        pendingCount = _state.value.pendingCount + 1,
                        accumulating = false,
                        lastRawText = scan.rawText,
                        todayCount = _state.value.todayCount + 1,
                    )
                }
                if (invoiceNumbers.isNotEmpty()) successCount++
            }
            if (successCount == 0) {
                _state.value = _state.value.copy(message = "圖片中找不到 QR / barcode / 發票號碼")
            }
        }
    }

    /** User picked a tag chip → save the entire pending batch with that tag. */
    fun applyTagToBatch(tagId: UUID) {
        finishBatch(tagId, "PICKER_AT_SCAN")
    }

    /** User pressed 「略過」→ save batch with sessionId only, no tag. */
    fun skipBatch() {
        finishBatch(tagId = null, via = "SKIP")
    }

    private fun finishBatch(tagId: UUID?, via: String) {
        val scanIds = _state.value.pendingScanIds
        if (scanIds.isEmpty()) return
        val sessionId = UUID.randomUUID().toString()
        viewModelScope.launch {
            scanRepo.applySessionAndTag(scanIds, sessionId, tagId, via)
        }
        // Prompt to open a URL whenever the user actively committed the batch (tag
        // OR 略過) — both of those are explicit decisions where they might still
        // want to visit the link. Only auto-skip-on-leave skips the prompt
        // because the user is navigating away.
        val urlPrompt = if (via != "AUTO_SKIP_ON_LEAVE") firstUrlInBatch() else null
        pendingSeenRaws.clear()
        pendingBatchRaws.clear()
        sawEmptyRightInBatch = false
        _state.value = _state.value.copy(
            pendingScanIds = emptyList(),
            pendingCount = 0,
            accumulating = false,
            ocrBatchNumber = null,
            ocrBatchPeriodCode = null,
            completeness = BatchCompleteness(CompletenessStatus.EMPTY, ""),
            eInvoice = null,
            lastBoxes = emptyList(),
            pendingUrlOpen = urlPrompt,
        )
        // AUTO_SKIP_ON_LEAVE doesn't deserve a cooldown — user is leaving anyway.
        if (via != "AUTO_SKIP_ON_LEAVE") startCooldownIfNeeded()
    }

    private fun firstUrlInBatch(): String? =
        pendingBatchRaws
            .map { it.trim() }
            .firstOrNull {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true)
            }

    fun consumePendingUrlOpen(): String? {
        val url = _state.value.pendingUrlOpen ?: return null
        _state.value = _state.value.copy(pendingUrlOpen = null)
        return url
    }

    fun dismissPendingUrlOpen() {
        if (_state.value.pendingUrlOpen != null) {
            _state.value = _state.value.copy(pendingUrlOpen = null)
        }
    }

    /** User pressed 「放棄」→ delete pending scans entirely (no save). For misscans /
     *  OCR mistakes — start clean. */
    fun discardBatch() {
        val scanIds = _state.value.pendingScanIds
        if (scanIds.isEmpty()) return
        viewModelScope.launch {
            scanIds.forEach { scanRepo.delete(it) }
        }
        // Wipe recency for these raws too so user can immediately re-scan them
        // (unlike a normal save where 30s dedupe would block).
        pendingBatchRaws.forEach { raw ->
            recentIngestedAt.remove(dedupeKey(raw))
        }
        pendingSeenRaws.clear()
        pendingBatchRaws.clear()
        sawEmptyRightInBatch = false
        _state.value = _state.value.copy(
            pendingScanIds = emptyList(),
            pendingCount = 0,
            accumulating = false,
            ocrBatchNumber = null,
            ocrBatchPeriodCode = null,
            completeness = BatchCompleteness(CompletenessStatus.EMPTY, ""),
            eInvoice = null,
            lastBoxes = emptyList(),
            todayCount = (_state.value.todayCount - scanIds.size).coerceAtLeast(0),
        )
    }

    /** User pressed 「+繼續累積」→ unblock camera, hide chips until next scan. */
    fun continueAccumulating() {
        if (_state.value.pendingScanIds.isEmpty()) return
        _state.value = _state.value.copy(accumulating = true)
    }

    /**
     * Called when the scanner screen is leaving (user navigates away).
     * If a batch is pending, auto-skip so scans aren't stranded without sessionId.
     */
    fun onLeaveScreen() {
        if (_state.value.pendingScanIds.isNotEmpty()) {
            finishBatch(tagId = null, via = "AUTO_SKIP_ON_LEAVE")
        }
    }

    fun clearBox() {
        _state.value = _state.value.copy(lastBoxes = emptyList())
    }

    fun toggleOcrMode() {
        _state.value = _state.value.copy(ocrMode = !_state.value.ocrMode)
    }

    /**
     * Live-camera OCR result: ingest each new paper-invoice match into the batch,
     * and if [framePeriodCode] is provided, retro-fit it onto any existing
     * paper-invoice scans in the current batch that still lack a period.
     */
    fun onPaperInvoicesFromOcr(matches: List<PaperInvoiceMatch>, framePeriodCode: String?) {
        if (inCooldown()) return
        // Allow follow-up frames (period only) even when chips are showing — they
        // augment the in-progress batch without creating new pending entries.
        val canIngestNew = _state.value.pendingScanIds.isEmpty() || _state.value.accumulating

        viewModelScope.launch {
            if (canIngestNew) {
                // Workflow: confirm number first (must be 10-char 字軌+8位), then
                // attach period in follow-up frames. So the dedupe gate runs on
                // the number alone — DB existsByInvoiceNumber covers both paper
                // and e-invoice forms (LIKE 'AB12345678%' matches paper rawText
                // exactly + e-invoice header prefix).
                for (match in matches) {
                    val key = "raw:${match.number}"
                    if (key in pendingSeenRaws) continue          // within batch dedupe (silent)
                    if (isRecentlyIngested(key)) continue          // 30s recency (silent)
                    // Session LRU cache — skip DB call when we already know.
                    val cached = sessionInvoiceCache.get(match.number) == true
                    if (cached) {
                        _state.value = _state.value.copy(duplicateNoticeAt = System.nanoTime())
                        continue
                    }
                    if (scanRepo.existsByInvoiceNumber(match.number)) {
                        sessionInvoiceCache.put(match.number, true)
                        _state.value = _state.value.copy(duplicateNoticeAt = System.nanoTime())
                        continue
                    }
                    val effectivePeriod = match.periodCode ?: framePeriodCode
                    val parsedJson = effectivePeriod?.let {
                        """{"periodCode":"$it","kind":"paper"}"""
                    } ?: """{"kind":"paper"}"""
                    pendingSeenRaws += key
                    markIngested(key)
                    if (_state.value.ocrBatchNumber == null) {
                        _state.value = _state.value.copy(ocrBatchNumber = match.number)
                    }
                    if (effectivePeriod != null && _state.value.ocrBatchPeriodCode == null) {
                        _state.value = _state.value.copy(ocrBatchPeriodCode = effectivePeriod)
                    }
                    val scan = ScanEntity(
                        id = UUID.randomUUID(),
                        rawText = match.number,
                        format = ScanFormat.UNKNOWN.name,
                        parsedType = ParsedType.TEXT.name,
                        parsedData = parsedJson,
                        note = null,
                        imageUri = null,
                        pinned = false,
                        createdAt = Instant.now(),
                        sessionId = null,
                    )
                    scanRepo.insert(scan)
                    sessionInvoiceCache.put(match.number, true)
                    _state.value = _state.value.copy(
                        pendingScanIds = _state.value.pendingScanIds + scan.id,
                        pendingCount = _state.value.pendingCount + 1,
                        accumulating = false,
                        lastRawText = match.number,
                        lastFlashAt = System.nanoTime(),
                        todayCount = _state.value.todayCount + 1,
                    )
                }
            }

            // Update status state if this frame has a period (regardless of new matches)
            if (framePeriodCode != null && _state.value.ocrBatchPeriodCode == null) {
                _state.value = _state.value.copy(ocrBatchPeriodCode = framePeriodCode)
            }

            // Backfill period onto existing paper-invoice scans in this batch
            // that don't have one yet.
            if (framePeriodCode != null && _state.value.pendingScanIds.isNotEmpty()) {
                _state.value.pendingScanIds.forEach { scanId ->
                    val scan = scanRepo.byId(scanId) ?: return@forEach
                    val pd = scan.parsedData
                    if (pd?.contains("\"kind\":\"paper\"") == true &&
                        pd.contains("\"periodCode\"") != true
                    ) {
                        scanRepo.updateParsedData(
                            scanId,
                            """{"periodCode":"$framePeriodCode","kind":"paper"}""",
                        )
                    }
                }
            }
            recomputeCompleteness()
        }
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }

    private fun makeScanEntity(input: BarcodeInput, imageUri: String?): ScanEntity {
        val parsed = decoder.decode(input)
        return ScanEntity(
            id = UUID.randomUUID(),
            rawText = parsed.rawText,
            format = parsed.format.name,
            parsedType = parsed.parsedType.name,
            parsedData = parsed.parsedDataJson,
            note = null,
            imageUri = imageUri,
            pinned = false,
            createdAt = Instant.now(),
            sessionId = null,    // assigned at finishBatch
        )
    }
}
