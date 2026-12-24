package care

import care.core.PreviewTransform
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewTransformTest {
    @Test fun fillsCompleteWiderScreenWithoutBlackBars() {
        // 16:9 frame on a 20:9 phone: width fills the complete screen; only the
        // minimum top/bottom edge crop is used. No stretch and no camera zoom.
        val t = PreviewTransform.of(1280, 720, 2400, 1080)
        assertEquals(2400.0 / 1280.0, t.scale, 1e-9)
        assertEquals(2400.0, t.drawnW, 1e-9)
        assertEquals(1350.0, t.drawnH, 1e-9)
        assertEquals(0.0, t.offsetX, 1e-9)
        assertEquals(-135.0, t.offsetY, 1e-9)
        assertEquals(0f, t.toScreenX(0.0), 0.01f)
        assertEquals(2400f, t.toScreenX(1.0), 0.01f)
        assertEquals(1200f, t.centreX(), 0.01f)
        assertEquals(540f, t.centreY(), 0.01f)
    }

    @Test fun fillsCompleteLandscapeScreenFrom43Frame() {
        val t = PreviewTransform.of(1280, 960, 1920, 1080)
        assertEquals(1.5, t.scale, 1e-9)
        assertEquals(1920.0, t.drawnW, 1e-9)
        assertEquals(1440.0, t.drawnH, 1e-9)
        assertEquals(0.0, t.offsetX, 1e-9)
        assertEquals(-180.0, t.offsetY, 1e-9)
    }

    @Test fun neverStretchesAspectRatio() {
        val t = PreviewTransform.of(960, 720, 2340, 1080)
        assertEquals(960.0 / 720.0, t.drawnW / t.drawnH, 1e-9)
    }

    @Test fun degenerateSizesAreSafe() {
        val t = PreviewTransform.of(0, 0, 1920, 1080)
        assertEquals(0.0, t.scale, 1e-9)
    }

    @Test fun scopeZoomMagnifiesAboutCentreAndKeepsCentreFixed() {
        val normal = PreviewTransform.of(1280, 720, 1920, 1080)
        val scoped = PreviewTransform.of(1280, 720, 1920, 1080, zoom = 3.0)
        assertEquals(normal.scale * 3.0, scoped.scale, 1e-9)
        assertEquals(normal.centreX(), scoped.centreX(), 0.01f)
        assertEquals(normal.centreY(), scoped.centreY(), 0.01f)
        // a point right of centre moves 3x further from centre under scope
        val dxN = normal.toScreenX(0.6) - normal.centreX()
        val dxS = scoped.toScreenX(0.6) - scoped.centreX()
        assertEquals(dxN * 3f, dxS, 0.1f)
    }
}
