package tw.aidaris.anyqr.data.files

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ScanImageStoreTest {
    @Test
    fun importImageWritesCopyToPrivateDirAndDeleteRemovesIt() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val src = File(ctx.cacheDir, "src.bin")
        src.writeBytes("PNG_BYTES".toByteArray())
        val store = ScanImageStore(ctx)
        val uriStr = store.importImage(Uri.fromFile(src))
        val dest = File(Uri.parse(uriStr).path!!)
        assertThat(dest.exists()).isTrue()
        assertThat(dest.readText()).isEqualTo("PNG_BYTES")
        store.delete(uriStr)
        assertThat(dest.exists()).isFalse()
    }
}
