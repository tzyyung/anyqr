package tw.aidaris.anyqr.data.decode

enum class ScanFormat {
    QR_CODE, AZTEC, CODE_128, CODE_39, CODE_93, CODABAR, DATA_MATRIX,
    EAN_13, EAN_8, ITF, PDF417, UPC_A, UPC_E, UNKNOWN,
}

enum class ParsedType { URL, VCARD, WIFI, EMAIL, PHONE, GEO, TEXT }

data class ParsedScan(
    val rawText: String,
    val format: ScanFormat,
    val parsedType: ParsedType,
    /** JSON of structured fields if any; null when parsedType is TEXT or no useful structure. */
    val parsedDataJson: String?,
)
