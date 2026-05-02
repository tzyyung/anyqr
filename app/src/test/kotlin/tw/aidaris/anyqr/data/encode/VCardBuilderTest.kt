package tw.aidaris.anyqr.data.encode

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VCardBuilderTest {
    private val builder = VCardBuilder()

    @Test
    fun nameOnlyProducesValidVCard() {
        val out = builder.build(VCard(name = "王小明"))
        assertThat(out).startsWith("BEGIN:VCARD")
        assertThat(out).endsWith("END:VCARD")
        assertThat(out).contains("FN:王小明")
        assertThat(out).contains("VERSION:3.0")
    }

    @Test
    fun fullCardWithSpecialCharsIsEscaped() {
        val out = builder.build(
            VCard(
                name = "王 小明",
                org = "Aidaris, Inc",
                title = "工程師;主管",
                phone = "+886-912345678",
                email = "anson@aidaris.com",
                website = "https://aidaris.tw",
                address = "Taipei, Taiwan",
            )
        )
        assertThat(out).contains("ORG:Aidaris\\, Inc")
        assertThat(out).contains("TITLE:工程師\\;主管")
        assertThat(out).contains("TEL:+886-912345678")
        assertThat(out).contains("EMAIL:anson@aidaris.com")
        assertThat(out).contains("URL:https://aidaris.tw")
        assertThat(out).contains("ADR:;;Taipei\\, Taiwan;;;")
    }

    @Test
    fun blankOptionalFieldsAreOmitted() {
        val out = builder.build(VCard(name = "X", org = "", phone = null))
        assertThat(out).doesNotContain("ORG:")
        assertThat(out).doesNotContain("TEL:")
    }
}
