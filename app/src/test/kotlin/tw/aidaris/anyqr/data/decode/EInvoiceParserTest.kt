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
        assertThat(inv.items).containsExactly("鉛筆", "橡皮擦").inOrder()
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
    fun parsesRightItemNames() {
        val right = "**" + "鉛筆:1:50:橡皮擦:1:14:筆記本:2:30"
        assertThat(parser.parseRightItemNames(right))
            .containsExactly("鉛筆", "橡皮擦", "筆記本").inOrder()
    }

    @Test
    fun rightWithoutPrefixReturnsEmpty() {
        assertThat(parser.parseRightItemNames("not a right qr")).isEmpty()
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
        assertThat(inv.items).containsExactly("招牌料理一", "招牌料理二").inOrder()
    }
}
