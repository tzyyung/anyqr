package tw.aidaris.anyqr.ui.scanner

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class MapImageBoxToViewTest {

    @Test
    fun rotation0_sameSize_isIdentity() {
        val r = mapImageBoxToView(
            10f, 20f, 110f, 220f,
            rawW = 1000, rawH = 2000,
            rotation = 0,
            viewW = 1000, viewH = 2000,
        )
        assertThat(r.left).isWithin(0.5f).of(10f)
        assertThat(r.top).isWithin(0.5f).of(20f)
        assertThat(r.right).isWithin(0.5f).of(110f)
        assertThat(r.bottom).isWithin(0.5f).of(220f)
    }

    @Test
    fun rotation90_landscapeImageToPortraitView_putsLeftTopAtRightTop() {
        // Raw image is 2000 wide × 1000 tall (landscape sensor).
        // Box at (left=100, top=200, right=200, bottom=400) in raw image.
        // After rotating 90° CW the image becomes 1000 wide × 2000 tall (portrait).
        // The original (left=100, top=200) maps to (rotW - 200, 100) = (800, 100) post-rotate.
        // The original (right=200, bottom=400) maps to (rotW - 400, 200) = (600, 200) post-rotate.
        // So rotated box = (left=600, top=100, right=800, bottom=200) in 1000×2000 space.
        // PreviewView is also 1000×2000 → no scaling, no offset.
        val r = mapImageBoxToView(
            100f, 200f, 200f, 400f,
            rawW = 2000, rawH = 1000,
            rotation = 90,
            viewW = 1000, viewH = 2000,
        )
        assertThat(r.left).isWithin(0.5f).of(600f)
        assertThat(r.top).isWithin(0.5f).of(100f)
        assertThat(r.right).isWithin(0.5f).of(800f)
        assertThat(r.bottom).isWithin(0.5f).of(200f)
    }

    @Test
    fun fillCenterCropsLongAxisEvenly() {
        // Rotated image is 1000×2000 (post-90°). View is 800×2000 — narrower.
        // FILL_CENTER picks scale = max(800/1000, 2000/2000) = max(0.8, 1.0) = 1.0
        // So display = 1000×2000, view = 800×2000 → crop 100 px on left and 100 on right.
        // Box at (left=600, top=100, right=800, bottom=200) → view: (500, 100, 700, 200).
        val r = mapImageBoxToView(
            100f, 200f, 200f, 400f,
            rawW = 2000, rawH = 1000,
            rotation = 90,
            viewW = 800, viewH = 2000,
        )
        assertThat(r.left).isWithin(0.5f).of(500f)
        assertThat(r.top).isWithin(0.5f).of(100f)
        assertThat(r.right).isWithin(0.5f).of(700f)
        assertThat(r.bottom).isWithin(0.5f).of(200f)
    }
}
