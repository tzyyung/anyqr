package tw.aidaris.anyqr.data.decode

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Parsed Taiwan MoF e-invoice (電子發票證明聯) data extracted from a left/right QR.
 * Spec: 財政部「電子發票證明聯一維二維條碼規格」.
 *
 * The left QR carries the header (78+ chars ASCII):
 *   1-10  invoice number (e.g. "AB12345678")
 *   11-17 ROC date YYYMMDD (民國年, e.g. "1130601" = 2024-06-01)
 *   18-21 random code (4 digits)
 *   22-29 sales amount (8 hex chars, NTD before tax)
 *   30-37 total amount (8 hex chars, NTD with tax)
 *   38-45 buyer tax id (8 chars, "00000000" if none)
 *   46-53 seller tax id (8 chars)
 *   54-77 encrypted verification (24 chars)
 *   78+   ':<encType>:<itemCount>:<encoding>:<itemNames...>'
 *
 * Right QR starts with "**" and continues item details.
 */
data class EInvoiceItem(val name: String, val quantity: String, val unitPrice: String)

data class EInvoice(
    val invoiceNumber: String,         // e.g. "AB-12345678"
    val isoDate: String,               // "2024-06-01"
    val randomCode: String,            // "9876"
    val salesAmountNtd: Long,
    val totalAmountNtd: Long,
    val buyerTaxId: String?,           // null if 00000000
    val sellerTaxId: String,
    val items: List<EInvoiceItem>,
)

@Singleton
class EInvoiceParser @Inject constructor() {

    /** Returns null if [raw] doesn't look like a Taiwan e-invoice left QR. */
    fun parseLeft(raw: String): EInvoice? {
        if (raw.length < 77) return null
        // Left QR is ASCII; reject if not.
        if (!raw.substring(0, 77).all { it.code in 0..0x7F }) return null

        return runCatching {
            val number = raw.substring(0, 10)
            // 2-letter prefix + 8-digit number
            if (!number.substring(0, 2).all { it.isLetter() }) return null
            if (!number.substring(2, 10).all { it.isDigit() }) return null

            val rocDate = raw.substring(10, 17)
            if (!rocDate.all { it.isDigit() }) return null
            val rocYear = rocDate.substring(0, 3).toInt()
            val month = rocDate.substring(3, 5).toInt()
            val day = rocDate.substring(5, 7).toInt()
            if (month !in 1..12 || day !in 1..31) return null
            val gregYear = rocYear + 1911
            val isoDate = "%04d-%02d-%02d".format(gregYear, month, day)

            val random = raw.substring(17, 21)
            if (!random.all { it.isDigit() }) return null

            val sales = raw.substring(21, 29).toLong(16)
            val total = raw.substring(29, 37).toLong(16)

            val buyer = raw.substring(37, 45).takeIf { it != "00000000" }
            val seller = raw.substring(45, 53)

            // Items live after the encrypted block in colon-separated fields
            // Format roughly: ...verifyCode:<encType>:<itemCount>:<encoding>:<name1>:<qty1>:<price1>:<name2>:...
            // We just extract names — index 3, 6, 9, ... (0-indexed within colon-fields after the 4-field header)
            val items = extractItems(raw)

            EInvoice(
                invoiceNumber = "${number.substring(0, 2)}-${number.substring(2)}",
                isoDate = isoDate,
                randomCode = random,
                salesAmountNtd = sales,
                totalAmountNtd = total,
                buyerTaxId = buyer,
                sellerTaxId = seller,
                items = items,
            )
        }.getOrNull()
    }

    /** Right QR starts with "**" and contains additional item triples. */
    fun parseRightItems(raw: String): List<EInvoiceItem> {
        if (!raw.startsWith("**")) return emptyList()
        // Some POS emit an extra ":" right after "**" (an empty leading field,
        // probably 加密驗證資訊3). Without dropping it the 3-field chunking is off
        // by one and item names land in the qty slot.
        val fields = raw.substring(2).split(":").dropWhile { it.isBlank() }
        return fields.chunkedItems()
    }

    private fun extractItems(rawLeft: String): List<EInvoiceItem> {
        val tail = rawLeft.substringAfter(":", missingDelimiterValue = "").ifEmpty { return emptyList() }
        val fields = tail.split(":")
        // Per 財政部 spec the colon section after the verify code is:
        //   <加密驗證資訊2>:<銷售類別>:<品項數>:<編碼方式>:<品名1>:<數量1>:<單價1>:<品名2>:...
        if (fields.size < 5) return emptyList()
        return fields.drop(4).chunkedItems()
    }

    private fun List<String>.chunkedItems(): List<EInvoiceItem> =
        chunked(3).mapNotNull { c ->
            val name = c.getOrNull(0)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            EInvoiceItem(
                name = name,
                quantity = c.getOrNull(1).orEmpty().trim(),
                unitPrice = c.getOrNull(2).orEmpty().trim().trimEnd { it.code !in 0x30..0x39 && it !in setOf('-', '.', ',') },
            )
        }

    /** Returns true if the raw text looks like the left QR of a Taiwan e-invoice. */
    fun looksLikeLeft(raw: String): Boolean = parseLeft(raw) != null

    /**
     * Parses a Taiwan e-invoice 1D barcode. Format: 5-digit period + 2-letter +
     * 8-digit invoice number (15 chars total, alphanumeric).
     * E.g. "11502AB12345678" → period=11502 (民國 115 年 1-2 月), number=AB-12345678.
     * Returns the invoice number ("AB-12345678") if it matches, else null.
     */
    fun parseBarcodeInvoiceNumber(raw: String): String? {
        if (raw.length != 15) return null
        val period = raw.substring(0, 5)
        val number = raw.substring(5, 15)
        if (!period.all { it.isDigit() }) return null
        // Period sanity: ROC year > 100, bimonthly period 01..06
        val rocYear = period.substring(0, 3).toIntOrNull() ?: return null
        val bimonth = period.substring(3, 5).toIntOrNull() ?: return null
        if (rocYear !in 100..200 || bimonth !in 1..6) return null
        if (!number.substring(0, 2).all { it.isLetter() }) return null
        if (!number.substring(2, 10).all { it.isDigit() }) return null
        return "${number.substring(0, 2)}-${number.substring(2)}"
    }

    /**
     * Returns true if [raw] is an e-invoice right QR with no actual item data —
     * i.e. just "**" plus whitespace/padding. These get scanned often (sales QRs always
     * print both squares) but carry no information beyond the marker.
     */
    fun isEmptyRightQr(raw: String): Boolean {
        if (!raw.startsWith("**")) return false
        val rest = raw.substring(2)
        return rest.isBlank() || parseRightItems(raw).isEmpty()
    }
}
