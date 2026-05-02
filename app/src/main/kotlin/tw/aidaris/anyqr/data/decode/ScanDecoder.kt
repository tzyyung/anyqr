package tw.aidaris.anyqr.data.decode

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScanDecoder @Inject constructor() {

    fun decode(input: BarcodeInput): ParsedScan {
        val format = mapFormat(input.format)
        val (type, json) = mapStructured(input)
        return ParsedScan(input.rawText, format, type, json)
    }

    private fun mapFormat(formatInt: Int): ScanFormat = when (formatInt) {
        FORMAT_QR_CODE -> ScanFormat.QR_CODE
        FORMAT_AZTEC -> ScanFormat.AZTEC
        FORMAT_CODE_128 -> ScanFormat.CODE_128
        FORMAT_CODE_39 -> ScanFormat.CODE_39
        FORMAT_CODE_93 -> ScanFormat.CODE_93
        FORMAT_CODABAR -> ScanFormat.CODABAR
        FORMAT_DATA_MATRIX -> ScanFormat.DATA_MATRIX
        FORMAT_EAN_13 -> ScanFormat.EAN_13
        FORMAT_EAN_8 -> ScanFormat.EAN_8
        FORMAT_ITF -> ScanFormat.ITF
        FORMAT_PDF417 -> ScanFormat.PDF417
        FORMAT_UPC_A -> ScanFormat.UPC_A
        FORMAT_UPC_E -> ScanFormat.UPC_E
        else -> ScanFormat.UNKNOWN
    }

    private fun mapStructured(input: BarcodeInput): Pair<ParsedType, String?> {
        val s = input.structured ?: return ParsedType.TEXT to null
        return when (s) {
            is BarcodeInput.Structured.Url ->
                ParsedType.URL to """{"url":${json(s.url)},"title":${json(s.title)}}"""
            is BarcodeInput.Structured.Email ->
                ParsedType.EMAIL to """{"address":${json(s.address)},"subject":${json(s.subject)},"body":${json(s.body)}}"""
            is BarcodeInput.Structured.Phone ->
                ParsedType.PHONE to """{"number":${json(s.number)}}"""
            is BarcodeInput.Structured.Wifi ->
                ParsedType.WIFI to """{"ssid":${json(s.ssid)},"password":${json(s.password)},"encryption":${json(s.encryption)}}"""
            is BarcodeInput.Structured.Geo ->
                ParsedType.GEO to """{"lat":${s.lat},"lng":${s.lng}}"""
            is BarcodeInput.Structured.VCard -> ParsedType.VCARD to buildString {
                append("""{"name":${json(s.name)},"org":${json(s.org)},"title":${json(s.title)},""")
                append(""""phones":[${s.phones.joinToString(",") { json(it) }}],""")
                append(""""emails":[${s.emails.joinToString(",") { json(it) }}]}""")
            }
        }
    }

    private fun json(s: String?): String =
        if (s == null) "null"
        else "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r") + "\""

    companion object {
        const val FORMAT_QR_CODE = 256
        const val FORMAT_AZTEC = 4096
        const val FORMAT_CODE_128 = 1
        const val FORMAT_CODE_39 = 2
        const val FORMAT_CODE_93 = 4
        const val FORMAT_CODABAR = 8
        const val FORMAT_DATA_MATRIX = 16
        const val FORMAT_EAN_13 = 32
        const val FORMAT_EAN_8 = 64
        const val FORMAT_ITF = 128
        const val FORMAT_PDF417 = 2048
        const val FORMAT_UPC_A = 512
        const val FORMAT_UPC_E = 1024
    }
}
