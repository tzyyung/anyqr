package tw.aidaris.anyqr.data.lottery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Prize tier with winning numbers and the NTD reward amount. */
data class PrizeTier(
    val name: String,        // e.g. "特別獎", "特獎", "頭獎", "增開六獎"
    val ntd: Long,           // reward in NTD
    val winningNumbers: List<String>,    // 8-digit strings (or 3-digit for 增開六獎)
)

/**
 * One bimonthly period's lottery results.
 * `period` is "民國年期別", e.g. "11402" = 民國 114 年 第 2 期 (3-4 月).
 */
data class LotteryPeriod(
    val period: String,
    val tiers: List<PrizeTier>,
)

@Singleton
class LotteryService @Inject constructor() {

    private val xmlUrl = "https://invoice.etax.nat.gov.tw/invoice.xml"

    /** Fetch the official XML, parse, return all periods (newest first). */
    suspend fun fetchPeriods(): List<LotteryPeriod> = withContext(Dispatchers.IO) {
        val text = downloadText(xmlUrl)
        parseRss(text)
    }

    private fun downloadText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.requestMethod = "GET"
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun parseRss(xml: String): List<LotteryPeriod> {
        // The official XML is RSS 2.0; <item> has a <title> like "111年09-10月" and
        // a <description> CDATA section containing prize HTML. Robust XML parsing
        // is overkill for two known fields; pull them with regex.
        val itemRegex = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
        val titleRegex = Regex("""<title>\s*<!\[CDATA\[(.*?)]]>\s*</title>|<title>(.*?)</title>""")
        val descRegex = Regex(
            """<description>\s*<!\[CDATA\[(.*?)]]>\s*</description>|<description>(.*?)</description>""",
            RegexOption.DOT_MATCHES_ALL,
        )

        return itemRegex.findAll(xml).mapNotNull { m ->
            val itemBody = m.groupValues[1]
            val title = titleRegex.find(itemBody)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
                ?.trim().orEmpty()
            val desc = descRegex.find(itemBody)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
                .orEmpty()
            if (title.isEmpty() || desc.isEmpty()) return@mapNotNull null

            val period = parsePeriodCode(title) ?: return@mapNotNull null
            val tiers = parseTiers(desc)
            if (tiers.isEmpty()) return@mapNotNull null
            LotteryPeriod(period, tiers)
        }.toList()
    }

    /** "111年09-10月" → "11105" (民國 111 年 5 期). */
    private fun parsePeriodCode(title: String): String? {
        val m = Regex("""(\d+)\s*年\s*(\d{1,2})-(\d{1,2})\s*月""").find(title) ?: return null
        val year = m.groupValues[1].toIntOrNull() ?: return null
        val startMonth = m.groupValues[2].toIntOrNull() ?: return null
        val period = (startMonth + 1) / 2  // 01-02 → 1, 03-04 → 2, ...
        return "%03d%02d".format(year, period)
    }

    /**
     * Parse the prize HTML. Common shapes seen in the official feed:
     *   特別獎 1,000 萬：12345678
     *   特獎 200 萬：23456789
     *   頭獎 20 萬：34567890、45678901、56789012
     *   增開六獎 200 元：123、456
     */
    private fun parseTiers(desc: String): List<PrizeTier> {
        // strip HTML tags so we can run line-based regex
        val plain = desc.replace(Regex("""<[^>]+>"""), "\n")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+""", RegexOption.MULTILINE), " ")

        val tiers = mutableListOf<PrizeTier>()

        fun pickNumbers(after: String): List<String> {
            // separators: comma, Chinese comma, dot-style "、"
            return after.split('、', ',', '，', ' ', '。')
                .map { it.trim() }
                .filter { it.matches(Regex("""\d{3,8}""")) }
        }

        listOf(
            "特別獎" to 10_000_000L,
            "特獎" to 2_000_000L,
            "頭獎" to 200_000L,
            "增開六獎" to 200L,
        ).forEach { (name, ntd) ->
            val pat = Regex("""$name[^：:]*[:：]\s*([0-9、,，。\s]+?)(?=$|頭獎|二獎|三獎|四獎|五獎|六獎|增開|特獎|特別獎|￡|$)""")
            val m = pat.find(plain) ?: return@forEach
            val nums = pickNumbers(m.groupValues[1])
            if (nums.isNotEmpty()) tiers += PrizeTier(name, ntd, nums)
        }
        return tiers
    }
}

/**
 * Match an 8-digit invoice number against [period]'s tiers.
 * Returns the winning amount in NTD, or 0 if not winning.
 *
 * Rules (per 統一發票):
 * - 特別獎 / 特獎: full 8-digit match
 * - 頭獎: full 8-digit match → 20萬; suffixes from 7→2 digits → 4萬/1萬/4千/1千/4百/2百
 * - 增開六獎: last 3 digits match → 200元
 */
fun matchInvoice(invoiceNumberDigits: String, period: LotteryPeriod): Long {
    if (invoiceNumberDigits.length != 8 || !invoiceNumberDigits.all { it.isDigit() }) return 0
    var best = 0L
    period.tiers.forEach { tier ->
        when (tier.name) {
            "特別獎", "特獎" -> {
                if (tier.winningNumbers.any { it == invoiceNumberDigits }) {
                    if (tier.ntd > best) best = tier.ntd
                }
            }
            "頭獎" -> {
                // 頭獎 carries 3 winning numbers per period. Cascade tail-match
                // each one (8→3 digits) and keep the LONGEST match across all
                // three — otherwise a 7-digit tail match against winner #2 is
                // shadowed if winner #1 happened to match 4 digits first.
                var bestTail = 0
                tier.winningNumbers.forEach { winner ->
                    if (winner.length == 8) {
                        val tail = (8 downTo 3).firstOrNull { len ->
                            invoiceNumberDigits.takeLast(len) == winner.takeLast(len)
                        } ?: 0
                        if (tail > bestTail) bestTail = tail
                    }
                }
                val ntd = when (bestTail) {
                    8 -> 200_000L
                    7 -> 40_000L
                    6 -> 10_000L
                    5 -> 4_000L
                    4 -> 1_000L
                    3 -> 200L
                    else -> 0L
                }
                if (ntd > best) best = ntd
            }
            "增開六獎" -> {
                if (tier.winningNumbers.any { it.length == 3 && it == invoiceNumberDigits.takeLast(3) }) {
                    if (tier.ntd > best) best = tier.ntd
                }
            }
        }
    }
    return best
}
