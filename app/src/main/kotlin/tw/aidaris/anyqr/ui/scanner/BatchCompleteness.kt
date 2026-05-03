package tw.aidaris.anyqr.ui.scanner

import tw.aidaris.anyqr.data.db.ScanEntity
import tw.aidaris.anyqr.data.decode.EInvoiceParser

/** Status describing how complete the user's current batch looks. */
enum class CompletenessStatus {
    EMPTY,      // batch is empty
    WAITING,    // captured something but not enough yet
    PARTIAL,    // some required pieces in, others missing (orange)
    COMPLETE,   // everything needed for this kind is captured (green)
}

/**
 * Snapshot of the current batch's completeness, plus what the user should do next.
 * Designed so the chip bar / banner can render a consistent UI regardless of which
 * scan type the batch represents.
 */
data class BatchCompleteness(
    val status: CompletenessStatus,
    /** Short status label, e.g. "新電子發票 — 品項 2/4". */
    val label: String,
    /** Optional progress: 0..1 if [status] is meaningful as a fraction; else null. */
    val progress: Float? = null,
    /** Tag name to visually highlight on the chip bar (best next action). */
    val suggestedTagName: String? = null,
)

object BatchCompletenessAnalyzer {

    private val parser = EInvoiceParser()
    private val paperKindMarker = "\"kind\":\"paper\""
    private val periodCodeRegex = Regex("""\"periodCode\":\"(\d{5})\"""")

    fun analyze(scans: List<ScanEntity>): BatchCompleteness {
        if (scans.isEmpty()) {
            return BatchCompleteness(CompletenessStatus.EMPTY, label = "")
        }

        // 1. Paper invoice (OCR) batch: rawText is 字軌+8位, parsedData carries kind=paper.
        val paperScans = scans.filter { it.parsedData?.contains(paperKindMarker) == true }
        if (paperScans.isNotEmpty()) {
            val first = paperScans.first()
            val periodPresent = periodCodeRegex.containsMatchIn(first.parsedData.orEmpty())
            return when {
                periodPresent ->
                    BatchCompleteness(
                        CompletenessStatus.COMPLETE,
                        label = "✓ 紙本發票完整：${first.rawText}",
                        suggestedTagName = "發票",
                    )
                else ->
                    BatchCompleteness(
                        CompletenessStatus.PARTIAL,
                        label = "✓ 號碼 ${first.rawText} / 對準日期再掃",
                    )
            }
        }

        // 2. New e-invoice batch: declared item count from left QR vs actual items
        //    (left QR's tail-section + right QR scans).
        val leftScan = scans.firstOrNull { parser.parseLeft(it.rawText) != null }
        val rightScans = scans.filter {
            it.rawText.startsWith("**") && parser.parseRightItems(it.rawText).isNotEmpty()
        }
        if (leftScan != null) {
            val left = parser.parseLeft(leftScan.rawText)!!
            val declared = parseDeclaredItemCount(leftScan.rawText)
            // Spec: 品項數 = total line count (left's tail + right's items combined),
            // NOT count of unique names. Two purchases of the same item are two
            // separate lines, so don't distinctBy here — that under-counts and
            // shows "PARTIAL 4/5" even when both QRs are fully scanned.
            val actual = left.items.size +
                rightScans.sumOf { parser.parseRightItems(it.rawText).size }
            return when {
                declared == null -> BatchCompleteness(
                    CompletenessStatus.COMPLETE,
                    label = "✓ 新電子發票",
                    suggestedTagName = "發票",
                )
                actual >= declared -> BatchCompleteness(
                    CompletenessStatus.COMPLETE,
                    label = "✓ 新電子發票完整 — 品項 $actual/$declared",
                    progress = 1f,
                    suggestedTagName = "發票",
                )
                actual > 0 -> BatchCompleteness(
                    CompletenessStatus.PARTIAL,
                    label = "新電子發票 — 品項 $actual/$declared (對右 QR 補完)",
                    progress = actual.toFloat() / declared.toFloat(),
                )
                else -> BatchCompleteness(
                    CompletenessStatus.PARTIAL,
                    label = "新電子發票 — 品項 0/$declared (對右 QR 掃)",
                    progress = 0f,
                )
            }
        }

        // 3. Right QR alone (no left). Useful information but incomplete.
        if (rightScans.isNotEmpty()) {
            return BatchCompleteness(
                CompletenessStatus.PARTIAL,
                label = "只有右 QR — 對準左 QR 補完",
            )
        }

        // 4. Barcode-only e-invoice batch (CODE_39 with valid invoice format
        //    but no left QR). Carries the invoice number — useful for lottery —
        //    but no items / amount / seller. Encourage user to scan the left QR.
        val barcodeScan = scans.firstOrNull {
            parser.parseBarcodeInvoiceNumber(it.rawText) != null
        }
        if (barcodeScan != null) {
            val invNum = parser.parseBarcodeInvoiceNumber(barcodeScan.rawText)
            return BatchCompleteness(
                CompletenessStatus.PARTIAL,
                label = "電子發票 $invNum (僅條碼) — 對左 QR 補明細",
                suggestedTagName = "發票",
            )
        }

        // 5. Default: trivial scan (URL / text / vCard etc). Always complete.
        return BatchCompleteness(
            CompletenessStatus.COMPLETE,
            label = if (scans.size == 1) "1 筆" else "${scans.size} 筆",
        )
    }

    /**
     * Pull the declared item count from a left-QR raw string. The colon section
     * after the verify code is `<加密驗證資訊2>:<銷售類別>:<品項數>:<編碼方式>:items...`
     * so the third field after the first ':' is the count.
     */
    private fun parseDeclaredItemCount(leftRaw: String): Int? {
        val tail = leftRaw.substringAfter(":", missingDelimiterValue = "")
        if (tail.isEmpty()) return null
        val fields = tail.split(":")
        if (fields.size < 3) return null
        return fields[2].trim().toIntOrNull()
    }
}
