package tw.aidaris.anyqr.data.decode

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EInvoiceParserTest {
    private val parser = EInvoiceParser()

    /**
     * Synthetic but format-correct left QR:
     * AB12345678 1130601 9876 00000064 00000064 00000000 12345678 ABCDABCDABCDABCDABCDABCD
     * trailing :**********:1:2:1:鉛筆:1:50:橡皮擦:1:14
     *   (4-field header: 加密驗證資訊2 / 加密類型 / 品項數 / 編碼方式)
     */
    private val sampleLeft =
        "AB12345678" +              // number
            "1130601" +             // 民國 113/06/01
            "9876" +                // random
            "00000064" +            // sales 100 NTD (0x64)
            "00000064" +            // total 100 NTD
            "00000000" +            // no buyer
            "12345678" +            // seller
            "ABCDABCDABCDABCDABCDABCD" +  // 24-char verify
            ":**********:1:2:1:鉛筆:1:50:橡皮擦:1:14"

    @Test
    fun parsesLeftHeader() {
        val inv = parser.parseLeft(sampleLeft)!!
        assertThat(inv.invoiceNumber).isEqualTo("AB-12345678")
        assertThat(inv.isoDate).isEqualTo("2024-06-01")
        assertThat(inv.randomCode).isEqualTo("9876")
        assertThat(inv.salesAmountNtd).isEqualTo(100L)
        assertThat(inv.totalAmountNtd).isEqualTo(100L)
        assertThat(inv.buyerTaxId).isNull()
        assertThat(inv.sellerTaxId).isEqualTo("12345678")
    }

    @Test
    fun extractsItemNamesFromLeftTail() {
        val inv = parser.parseLeft(sampleLeft)!!
        assertThat(inv.items.map { it.name }).containsExactly("鉛筆", "橡皮擦").inOrder()
    }

    @Test
    fun extractsItemQtyAndPrice() {
        val inv = parser.parseLeft(sampleLeft)!!
        val first = inv.items[0]
        assertThat(first.quantity).isEqualTo("1")
        assertThat(first.unitPrice).isEqualTo("50")
        val second = inv.items[1]
        assertThat(second.quantity).isEqualTo("1")
        assertThat(second.unitPrice).isEqualTo("14")
    }

    @Test
    fun rejectsRandomText() {
        assertThat(parser.parseLeft("https://example.com/menu")).isNull()
        assertThat(parser.parseLeft("hello world")).isNull()
        assertThat(parser.parseLeft("")).isNull()
    }

    @Test
    fun rejectsWrongHeaderShape() {
        // Numbers where letters should be
        val bad = "1234567890" + "1130601" + "9876" + "00000064".repeat(2) +
            "00000000" + "12345678" + "X".repeat(24)
        assertThat(parser.parseLeft(bad)).isNull()
    }

    @Test
    fun parsesRightItems() {
        val right = "**" + "鉛筆:1:50:橡皮擦:1:14:筆記本:2:30"
        val items = parser.parseRightItems(right)
        assertThat(items.map { it.name }).containsExactly("鉛筆", "橡皮擦", "筆記本").inOrder()
        assertThat(items[2].quantity).isEqualTo("2")
        assertThat(items[2].unitPrice).isEqualTo("30")
    }

    @Test
    fun rightWithoutPrefixReturnsEmpty() {
        assertThat(parser.parseRightItems("not a right qr")).isEmpty()
    }

    @Test
    fun parsesRightItemsWithLeadingColon() {
        // Real receipts sometimes emit "**:" (extra empty leading field) before items.
        // Without dropWhile-blank the 3-field chunking misaligns and names land in
        // the qty slot — observed on a 50嵐 receipt (飲料二:1:65).
        val items = parser.parseRightItems("**:飲料二:1:65")
        assertThat(items).hasSize(1)
        assertThat(items[0].name).isEqualTo("飲料二")
        assertThat(items[0].quantity).isEqualTo("1")
        assertThat(items[0].unitPrice).isEqualTo("65")
    }

    @Test
    fun parseBarcode_recognisesValid15CharCode() {
        assertThat(parser.parseBarcodeInvoiceNumber("11502AB12345678")).isEqualTo("AB-12345678")
        assertThat(parser.parseBarcodeInvoiceNumber("11106AB12345678")).isEqualTo("AB-12345678")
    }

    @Test
    fun parseBarcode_rejectsWrongLength() {
        assertThat(parser.parseBarcodeInvoiceNumber("AB12345678")).isNull()
        assertThat(parser.parseBarcodeInvoiceNumber("11502AB123456789")).isNull()
    }

    @Test
    fun parseBarcode_rejectsBadPeriodOrNumber() {
        // bimonth 09 invalid (>6)
        assertThat(parser.parseBarcodeInvoiceNumber("11509AB12345678")).isNull()
        // first two chars must be letters
        assertThat(parser.parseBarcodeInvoiceNumber("115021212345678")).isNull()
        // ROC year too small
        assertThat(parser.parseBarcodeInvoiceNumber("00102AB12345678")).isNull()
    }

    @Test
    fun parsesRealRestaurantInvoice() {
        // Real captured QR from a restaurant receipt. Two items: 招牌料理一 and 招牌料理二
        val real = "AB1234567811501152507000000E5000000F00000000012345678" +
            "ABbcJcb1oobyb8Ff4nQNRw==" +
            ":**********:2:2:1:招牌料理一:1:120:招牌料理二:1:120"
        val inv = parser.parseLeft(real)!!
        assertThat(inv.invoiceNumber).isEqualTo("AB-12345678")
        assertThat(inv.isoDate).isEqualTo("2026-01-15")
        assertThat(inv.totalAmountNtd).isEqualTo(0xF0L)  // 240
        assertThat(inv.sellerTaxId).isEqualTo("12345678")
        assertThat(inv.buyerTaxId).isNull()
        assertThat(inv.items.map { it.name }).containsExactly("招牌料理一", "招牌料理二").inOrder()
        assertThat(inv.items[0].quantity).isEqualTo("1")
        assertThat(inv.items[0].unitPrice).isEqualTo("120")
    }
}
