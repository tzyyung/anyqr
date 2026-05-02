package tw.aidaris.anyqr.data.decode

/**
 * Pure-data wrapper produced from ML Kit Barcode at the camera/image edge.
 * `format` and `valueType` use ML Kit constant integers.
 */
data class BarcodeInput(
    val rawText: String,
    val format: Int,
    val valueType: Int,
    val structured: Structured? = null,
) {
    sealed interface Structured {
        data class Url(val url: String, val title: String?) : Structured
        data class Email(val address: String, val subject: String?, val body: String?) : Structured
        data class Phone(val number: String) : Structured
        data class Wifi(val ssid: String?, val password: String?, val encryption: String?) : Structured
        data class Geo(val lat: Double, val lng: Double) : Structured
        data class VCard(
            val name: String?,
            val org: String?,
            val title: String?,
            val phones: List<String>,
            val emails: List<String>,
        ) : Structured
    }
}
