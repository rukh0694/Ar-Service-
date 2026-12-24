package care.face

import kotlin.math.*

/** One detected face in the UPRIGHT image (pixels). Landmarks: eye, eye, nose tip, mouth corner, mouth corner (x,y each). */
class FaceDetection(val x: Double, val y: Double, val w: Double, val h: Double, val lm: DoubleArray, val score: Double) {
    val cx get() = x + w / 2
    val cy get() = y + h / 2
}

/** Pose/shape proxies from the 5 landmarks. Proxies only; NOT calibrated head angles. */
class FaceGeometry(
    val eyeDist: Double,
    /** (nose.x - eyeMid.x) / eyeDist in image axes: ~0 frontal, grows when the head turns sideways. */
    val yaw: Double,
    /** nose vertical position between eyes and mouth: ~0.5-0.6 frontal. */
    val pitch: Double,
    /** nose offset along / across the eye line, normalised by eye distance (invariant to in-plane rotation). */
    val nx: Double, val ny: Double
) {
    companion object {
        fun from(d: FaceDetection): FaceGeometry? {
            if (d.lm.size < 10) return null
            var ax = d.lm[0]; var ay = d.lm[1]; var bx = d.lm[2]; var by = d.lm[3]
            if (ax > bx) { val tx = ax; ax = bx; bx = tx; val ty = ay; ay = by; by = ty } // left-to-right in the image
            val nxp = d.lm[4]; val nyp = d.lm[5]
            val mx = (d.lm[6] + d.lm[8]) / 2; val my = (d.lm[7] + d.lm[9]) / 2
            val ex = bx - ax; val ey = by - ay
            val eye = hypot(ex, ey)
            if (eye < 1e-6) return null
            val midx = (ax + bx) / 2; val midy = (ay + by) / 2
            val ux = ex / eye; val uy = ey / eye
            val vx = -uy; val vy = ux
            val dx = nxp - midx; val dy = nyp - midy
            val mouthDrop = my - midy
            val pitch = if (abs(mouthDrop) < 1e-6) 0.5 else dy / mouthDrop
            return FaceGeometry(eye, dx / eye, pitch, (dx * ux + dy * uy) / eye, (dx * vx + dy * vy) / eye)
        }
    }
}

enum class Liveness { UNCHECKED, PASS, SUSPECT }

/**
 * BASIC passive anti-spoofing, motion/geometry only. It looks for evidence of a real 3-D head:
 *  - PASS: the nose moves relative to the eyes (parallax) => 3-D structure.
 *  - SUSPECT: over >=2.5 s the face geometry is frozen, or the face rescales/foreshortens like a flat picture
 *    while the nose-to-eye relationship does not change.
 *  - UNCHECKED: not enough data yet.
 * It CANNOT guarantee liveness: a replayed video of a person, a mask, or a very still real face can fool or trip it.
 */
class LivenessGate {
    private class S(val t: Long, val nx: Double, val scale: Double)
    private val win = ArrayDeque<S>()
    private var passUntil = 0L

    companion object {
        const val WINDOW_MS = 3000L
        const val MIN_SAMPLES = 12
        const val MIN_SPAN_MS = 1500L
        const val SUSPECT_SPAN_MS = 2500L
        const val PARALLAX_RANGE = 0.07
        const val FROZEN_RANGE = 0.02
        const val PLANAR_SCALE_RANGE = 0.08
        const val PLANAR_NX_RANGE = 0.03
        const val PASS_HOLD_MS = 5000L
    }

    fun add(tMs: Long, g: FaceGeometry, faceH: Double) {
        win.addLast(S(tMs, g.nx, if (faceH > 1e-6) g.eyeDist / faceH else 0.0))
        while (win.isNotEmpty() && tMs - win.first().t > WINDOW_MS) win.removeFirst()
        if (nxRange() >= PARALLAX_RANGE && win.size >= MIN_SAMPLES) passUntil = tMs + PASS_HOLD_MS
    }

    private fun nxRange(): Double = if (win.isEmpty()) 0.0 else win.maxOf { it.nx } - win.minOf { it.nx }

    fun state(nowMs: Long): Liveness {
        if (nowMs < passUntil) return Liveness.PASS
        if (win.size < MIN_SAMPLES) return Liveness.UNCHECKED
        val span = win.last().t - win.first().t
        if (span < MIN_SPAN_MS) return Liveness.UNCHECKED
        if (span >= SUSPECT_SPAN_MS) {
            val nr = nxRange()
            val mean = win.map { it.scale }.average()
            val sr = if (mean > 1e-9) (win.maxOf { it.scale } - win.minOf { it.scale }) / mean else 0.0
            if (nr < FROZEN_RANGE) return Liveness.SUSPECT
            if (sr >= PLANAR_SCALE_RANGE && nr < PLANAR_NX_RANGE) return Liveness.SUSPECT
        }
        return Liveness.UNCHECKED
    }
}
