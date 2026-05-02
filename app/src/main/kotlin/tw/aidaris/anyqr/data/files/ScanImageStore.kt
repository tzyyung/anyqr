package tw.aidaris.anyqr.data.files

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScanImageStore @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val dir: File = File(ctx.filesDir, "scan_images").apply { mkdirs() }

    /** Copies the source URI into private storage; returns the destination file URI string. */
    fun importImage(source: Uri): String {
        val file = File(dir, "${UUID.randomUUID()}.bin")
        ctx.contentResolver.openInputStream(source).use { input ->
            requireNotNull(input) { "openInputStream returned null" }
            FileOutputStream(file).use { output -> input.copyTo(output) }
        }
        return Uri.fromFile(file).toString()
    }

    fun delete(uriString: String) {
        runCatching { File(Uri.parse(uriString).path!!).delete() }
    }
}
