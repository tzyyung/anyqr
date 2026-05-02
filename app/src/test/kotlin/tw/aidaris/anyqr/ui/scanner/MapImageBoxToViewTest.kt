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
    fun rotation90_uprightSpaceJustScales() {
        // Box arrives in upright (rotated) coords already (480×640 portrait).
        // View is 480×640 — no scaling needed.
        // Sensor frame was 640×480 landscape (rawW=640, rawH=480).
        val r = mapImageBoxToView(
            100f, 200f, 200f, 400f,
            rawW = 640, rawH = 480,
            rotation = 90,
            viewW = 480, viewH = 640,
        )
        assertThat(r.left).isWithin(0.5f).of(100f)
        assertThat(r.top).isWithin(0.5f).of(200f)
        assertThat(r.right).isWithin(0.5f).of(200f)
        assertThat(r.bottom).isWithin(0.5f).of(400f)
    }

    @Test
    fun rotation90_fillCenterCropsWidth() {
        // Sensor frame 640×480, rotation 90 → upright 480×640.
        // View is 360×640 — narrower.
        // FILL_CENTER scale = max(360/480, 640/640) = 1.0
        // Display = 480×640, view = 360×640 → crop 60 px on each side.
        // Box at upright (200, 300, 280, 380) → view: (140, 300, 220, 380).
        val r = mapImageBoxToView(
            200f, 300f, 280f, 380f,
            rawW = 640, rawH = 480,
            rotation = 90,
            viewW = 360, viewH = 640,
        )
        assertThat(r.left).isWithin(0.5f).of(140f)
        assertThat(r.top).isWithin(0.5f).of(300f)
        assertThat(r.right).isWithin(0.5f).of(220f)
        assertThat(r.bottom).isWithin(0.5f).of(380f)
    }

    @Test
    fun rotation90_actualPhoneNumbersFromLog() {
        // From real device log: raw=(197,303,283,386), rawDims=640x480, rot=90, view=1080x1926
        // upright = 480×640
        // scale = max(1080/480, 1926/640) = max(2.25, 3.009) = 3.009
        // dispW = 1444, dispH = 1926; offsetX = 182, offsetY = 0
        // view = (197*3.009 - 182, 303*3.009 - 0, 283*3.009 - 182, 386*3.009 - 0)
        //      = (411, 912, 670, 1162)
        val r = mapImageBoxToView(
            197f, 303f, 283f, 386f,
            rawW = 640, rawH = 480,
            rotation = 90,
            viewW = 1080, viewH = 1926,
        )
        assertThat(r.left).isWithin(2f).of(411f)
        assertThat(r.top).isWithin(2f).of(912f)
        assertThat(r.right).isWithin(2f).of(670f)
        assertThat(r.bottom).isWithin(2f).of(1162f)
    }
}
