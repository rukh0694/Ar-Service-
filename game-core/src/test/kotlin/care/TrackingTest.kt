package care

import care.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class TrackingTest {
    private fun square(cx: Double, cy: Double, side: Double) = doubleArrayOf(
        cx - side / 2, cy - side / 2, cx + side / 2, cy - side / 2, cx + side / 2, cy + side / 2, cx - side / 2, cy + side / 2)

    private fun orient(headingDeg: Double): Orientation {
        val h = Math.toRadians(headingDeg)
        val f = doubleArrayOf(sin(h), cos(h), 0.0); val r = doubleArrayOf(cos(h), -sin(h), 0.0); val u = doubleArrayOf(0.0, 0.0, 1.0)
        return Orientation(floatArrayOf(r[0].toFloat(), u[0].toFloat(), -f[0].toFloat(), r[1].toFloat(), u[1].toFloat(), -f[1].toFloat(), r[2].toFloat(), u[2].toFloat(), -f[2].toFloat()))
    }

    private fun mgr() = TrackManager(0.30, CameraIntrinsics(1000.0, 1280, 720, true, "test"))

    @Test fun distanceFromKnownMarkerSizeAndFocalLength() {
        val m = mgr()
        m.update(0, listOf(RawDetection(4, square(640.0, 360.0, 30.0))), 90, null)
        val v = m.views(0, 90, null).single()
        assertEquals(10.0, v.distM, 0.01)
        assertEquals(0.5, v.u!!, 1e-6); assertEquals(0.5, v.v!!, 1e-6)
        assertTrue("uncertainty must be reported", v.sigmaM > 0.1 && v.sigmaM < 3.0)
    }

    @Test fun rotationMapsSensorPixelsToUpright() {
        val m = mgr()
        val (x, y) = m.rotate(100.0, 50.0, 1280, 720, 90)
        assertEquals(670.0, x, 1e-9); assertEquals(100.0, y, 1e-9)
        assertEquals(Pair(720, 1280), m.uprightSize(1280, 720, 90)); assertEquals(Pair(1280, 720), m.uprightSize(1280, 720, 180))
    }

    @Test fun confidenceProgressesHighMediumLowLostThenExpires() {
        val m = mgr()
        for (i in 0 until 3) m.update(i * 33L, listOf(RawDetection(1, square(640.0, 360.0, 30.0))), 90, null)
        assertEquals(Confidence.HIGH, m.views(100, 90, null).single().confidence)
        assertEquals(Confidence.MEDIUM, m.views(66 + 300, 90, null).single().confidence)
        assertEquals(Confidence.LOW, m.views(66 + 800, 90, null).single().confidence)
        assertEquals(Confidence.LOST, m.views(66 + 2500, 90, null).single().confidence)
        m.update(66 + 6000, emptyList(), 90, null)
        assertTrue("stale track must expire", m.views(66 + 6000, 90, null).isEmpty())
    }

    @Test fun singleObservationIsOnlyLowConfidence() {
        val m = mgr(); m.update(0, listOf(RawDetection(1, square(640.0, 360.0, 30.0))), 90, null)
        assertEquals(Confidence.LOW, m.views(10, 90, null).single().confidence)
    }

    @Test fun implausibleJumpIsRejectedUntilItPersists() {
        val m = mgr()
        for (i in 0 until 3) m.update(i * 33L, listOf(RawDetection(2, square(640.0, 360.0, 30.0))), 90, null)
        val far = listOf(RawDetection(2, square(640.0, 360.0, 10.0)))
        assertEquals(listOf(2), m.update(100, far, 90, null).rejectedJumps)
        assertEquals(10.0, m.views(100, 90, null).single().distM, 0.5)
        m.update(133, far, 90, null)
        assertTrue(m.update(166, far, 90, null).accepted.contains(2))
        assertEquals(30.0, m.views(166, 90, null).single().distM, 0.5)
    }

    @Test fun duplicateMarkerIdsAreNeverAssigned() {
        val m = mgr()
        val r = m.update(0, listOf(RawDetection(7, square(300.0, 300.0, 30.0)), RawDetection(7, square(900.0, 300.0, 30.0)), RawDetection(8, square(640.0, 360.0, 30.0))), 90, null)
        assertEquals(setOf(7), r.duplicates)
        assertEquals(listOf(8), m.views(0, 90, null).map { it.markerId })
    }

    @Test fun gyroAssistKeepsLabelOnTargetWhenCameraTurns() {
        val intr = CameraIntrinsics(1000.0, 720, 1280, true, "test")
        val m = TrackManager(0.30, intr)
        val cx = 360.0 + 1000.0 * tan(Math.toRadians(5.0))
        for (i in 0 until 3) m.update(i * 33L, listOf(RawDetection(3, square(cx, 640.0, 30.0))), 0, orient(0.0))
        val seen = m.views(100, 0, orient(0.0)).single()
        assertFalse(seen.predicted); assertEquals(cx / 720.0, seen.u!!, 1e-6)
        val pred = m.views(900, 0, orient(5.0)).single()   // camera turned 5 degrees right, marker not re-detected
        assertTrue(pred.predicted); assertEquals(0.5, pred.u!!, 0.01); assertEquals(0.5, pred.v!!, 0.01)
        assertNull("target behind camera has no screen position", m.views(900, 0, orient(180.0)).single().u)
    }

    @Test fun orientationBasics() {
        val o = Orientation.facingNorthUpright()
        assertEquals(0.0, o.headingDeg(), 1e-6); assertEquals(0.0, o.elevationDeg(), 1e-6)
        val p = o.project(Orientation.fromHeadingElevation(10.0, 0.0))!!
        assertEquals(tan(Math.toRadians(10.0)), p.first, 1e-6)
        assertEquals(0.0, p.second, 1e-6)
        val up = o.project(Orientation.fromHeadingElevation(0.0, 10.0))!!
        assertTrue("looking up puts targets above centre (+y)", up.second > 0.17)
    }

    @Test fun targetingOnlyHitsFreshConfidentMarkersUnderCrosshair() {
        val m = mgr()
        for (i in 0 until 3) m.update(i * 33L, listOf(RawDetection(5, square(640.0, 360.0, 30.0))), 90, null)
        val (w, h) = m.uprightSize(1280, 720, 90)
        assertEquals(5, Targeting.pick(m.views(100, 90, null), w, h) { true }!!.markerId)
        assertNull(Targeting.pick(m.views(100, 90, null), w, h) { false })
        assertNull("stale/predicted marker must not be hittable", Targeting.pick(m.views(900, 90, null), w, h) { true })
        val off = mgr()
        for (i in 0 until 3) off.update(i * 33L, listOf(RawDetection(5, square(900.0, 360.0, 30.0))), 90, null)
        assertNull(Targeting.pick(off.views(100, 90, null), w, h) { true })
    }

    @Test fun cameraIntrinsicsFromSensorMetadataAreSanityChecked() {
        assertNotNull(CameraIntrinsics.fromSensor(4.7, 6.4, 1280, 720))
        assertNull(CameraIntrinsics.fromSensor(0.5, 6.4, 1280, 720))
        assertFalse(CameraIntrinsics.fromFov(640, 480).calibrated)
    }

    @Test fun landscapeScreenProjectionPutsEastOnTheRightAndAboveAbove() {
        // phone held in landscape (top edge to the left = Surface.ROTATION_90), camera facing north
        val land90 = Orientation(floatArrayOf(0f, -1f, 0f, 0f, 0f, -1f, 1f, 0f, 0f), 90)
        assertEquals(0.0, land90.headingDeg(), 1e-6); assertEquals(0.0, land90.elevationDeg(), 1e-6)
        val east = land90.project(Orientation.fromHeadingElevation(10.0, 0.0))!!
        assertEquals(tan(Math.toRadians(10.0)), east.first, 1e-6); assertEquals(0.0, east.second, 1e-6)
        val up = land90.project(Orientation.fromHeadingElevation(0.0, 10.0))!!
        assertTrue("target above the horizon is above the centre", up.second > 0.17 && Math.abs(up.first) < 1e-6)
        // the other landscape orientation (top edge to the right = ROTATION_270) must mirror correctly
        val land270 = Orientation(floatArrayOf(0f, 1f, 0f, 0f, 0f, -1f, -1f, 0f, 0f), 270)
        assertEquals(0.0, land270.headingDeg(), 1e-6)
        assertTrue(land270.project(Orientation.fromHeadingElevation(10.0, 0.0))!!.first > 0.17)
        assertTrue(land270.project(Orientation.fromHeadingElevation(0.0, 10.0))!!.second > 0.17)
    }

    @Test fun wideLandscapeFrameRotation0And180AndOffAxisMarker() {
        val intr = CameraIntrinsics(1000.0, 1280, 720, true, "test")
        val m = TrackManager(0.30, intr)
        // landscape upright image is the sensor image itself (rotation 0): a marker right of centre has u > 0.5
        m.update(0, listOf(RawDetection(1, square(900.0, 360.0, 30.0))), 0, null)
        val v = m.views(0, 0, null).single()
        assertEquals(900.0 / 1280.0, v.u!!, 1e-9); assertEquals(0.5, v.v!!, 1e-9); assertEquals(Pair(1280, 720), m.uprightSize(1280, 720, 0))
        val (x, y) = m.rotate(100.0, 50.0, 1280, 720, 180)
        assertEquals(1180.0, x, 1e-9); assertEquals(670.0, y, 1e-9)
        assertEquals(10.0, v.distM, 0.01)
    }
}
