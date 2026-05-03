package tw.aidaris.anyqr.ui.scanner

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExtractStoreNameTest {

    @Test fun chineseChainName() {
        val text = """
            店家A
            電子發票證明聯
            114年09-10月
            AB-12345678
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("店家A")
    }

    @Test fun latinChainWithDash() {
        // The bug we shipped: 7-ELEVEN was rejected by old "no digits" filter.
        val text = """
            7-ELEVEN
            電子發票證明聯
            114年09-10月
            AB-12345678
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("7-ELEVEN")
    }

    @Test fun latinChainWithDegreeSymbol() {
        val text = """
            85°C
            電子發票證明聯
            115年01-02月
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("85°C")
    }

    @Test fun rejectsReceiptVocabulary() {
        // 電子發票證明聯 / 統一發票 / 收據 / 更正 should never be picked.
        val text = """
            電子發票證明聯
            統一發票
            114年09-10月
            真心店家名稱
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("真心店家名稱")
    }

    @Test fun rejectsAddressShapedLine() {
        val text = """
            台北市信義區市府路45號
            店家A
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("店家A")
    }

    @Test fun fallsBackToLabelledLine() {
        // Top-of-receipt has nothing usable; "店名：XXX" deeper in should match.
        val text = """
            電子發票證明聯
            統一發票
            114年09-10月
            AB-12345678
            店名：店家A
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("店家A")
    }

    @Test fun fallsBackToCompanyNameLabel() {
        val text = """
            收據
            114年09-10月
            公司名稱：公司A
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("公司A")
    }

    @Test fun returnsNullWhenNoCandidate() {
        val text = """
            電子發票證明聯
            114年09-10月
            12345678
        """.trimIndent()
        assertThat(extractStoreName(text)).isNull()
    }

    @Test fun returnsNullForBlank() {
        assertThat(extractStoreName("")).isNull()
        assertThat(extractStoreName("   \n  \n")).isNull()
    }

    @Test fun rejectsTooLongLine() {
        val text = "這是一個非常非常非常非常非常非常非常非常非常非常長的店名超過上限字數"
        assertThat(extractStoreName(text)).isNull()
    }

    @Test fun rejectsTooShortLine() {
        val text = "壹\n壹\n壹"
        assertThat(extractStoreName(text)).isNull()
    }

    @Test fun rejectsMostlyDigits() {
        val text = """
            114-09-10-12345
            店家A
        """.trimIndent()
        assertThat(extractStoreName(text)).isEqualTo("店家A")
    }
}
