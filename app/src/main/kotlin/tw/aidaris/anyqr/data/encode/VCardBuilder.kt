package tw.aidaris.anyqr.data.encode

import javax.inject.Inject
import javax.inject.Singleton

data class VCard(
    val name: String,
    val org: String? = null,
    val title: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val website: String? = null,
    val address: String? = null,
)

@Singleton
class VCardBuilder @Inject constructor() {

    /** Builds a minimal vCard 3.0 text payload. */
    fun build(card: VCard): String = buildString {
        append("BEGIN:VCARD\n")
        append("VERSION:3.0\n")
        append("FN:").append(escape(card.name)).append('\n')
        card.org?.takeIf(String::isNotBlank)?.let { append("ORG:").append(escape(it)).append('\n') }
        card.title?.takeIf(String::isNotBlank)?.let { append("TITLE:").append(escape(it)).append('\n') }
        card.phone?.takeIf(String::isNotBlank)?.let { append("TEL:").append(escape(it)).append('\n') }
        card.email?.takeIf(String::isNotBlank)?.let { append("EMAIL:").append(escape(it)).append('\n') }
        card.website?.takeIf(String::isNotBlank)?.let { append("URL:").append(escape(it)).append('\n') }
        card.address?.takeIf(String::isNotBlank)?.let { append("ADR:;;").append(escape(it)).append(";;;\n") }
        append("END:VCARD")
    }

    /** vCard 3.0 escaping rules: backslash, comma, semicolon, newline. */
    private fun escape(s: String): String =
        s.replace("\\", "\\\\")
            .replace(",", "\\,")
            .replace(";", "\\;")
            .replace("\n", "\\n")
            .replace("\r", "")
}
