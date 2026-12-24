package care.core

import kotlin.math.*

/**
 * Camera intrinsics for the ANALYSIS image as delivered by the sensor (before rotation).
 * fPx is the focal length in pixels. When not calibrated it is an ESTIMATE from sensor metadata or a default FOV.
 */
data class CameraIntrinsics(val fPx: Double, val imageW: Int, val imageH: Int, val calibrated: Boolean, val source: String) {
    companion object {
        /** Fallback: assume a horizontal field of view (degrees) for the long image side. */
        fun fromFov(imageW: Int, imageH: Int, hfovDeg: Double = 65.0) =
            CameraIntrinsics((max(imageW, imageH) / 2.0) / tan(Math.toRadians(hfovDeg / 2)), imageW, imageH, false, "default ${hfovDeg.roundToInt()} deg FOV")

        /** From Camera2 metadata: focal length (mm) and physical sensor width (mm) of the long sensor edge. */
        fun fromSensor(focalMm: Double, sensorLongEdgeMm: Double, imageW: Int, imageH: Int): CameraIntrinsics? {
            if (focalMm <= 0 || sensorLongEdgeMm <= 0) return null
            val f = focalMm / sensorLongEdgeMm * max(imageW, imageH)
            val hfov = Math.toDegrees(2 * atan(max(imageW, imageH) / 2.0 / f))
            if (hfov < 40 || hfov > 110) return null
            return CameraIntrinsics(f, imageW, imageH, false, "sensor metadata (uncalibrated)")
        }
    }
}

/** Camera orientation as a 3x3 row-major rotation matrix mapping device axes to world ENU axes (Android getRotationMatrixFromVector). */
class Orientation(val r: FloatArray, val screenRotationDeg: Int = 0) {
    private fun colX() = doubleArrayOf(r[0].toDouble(), r[3].toDouble(), r[6].toDouble())
    private fun colY() = doubleArrayOf(r[1].toDouble(), r[4].toDouble(), r[7].toDouble())
    private fun neg(v: DoubleArray) = doubleArrayOf(-v[0], -v[1], -v[2])

    // The rotation matrix is expressed in the phone's natural (portrait) axes: X = natural right, Y = natural top, camera looks along -Z.
    // Screen right/up depend on how the screen is rotated (Surface.ROTATION_x in degrees):
    //   0: right=+X up=+Y | 90 (top edge to the left): right=-Y up=+X | 180: right=-X up=-Y | 270 (top edge to the right): right=+Y up=-X
    fun right(): DoubleArray = when (((screenRotationDeg % 360) + 360) % 360) { 90 -> neg(colY()); 180 -> neg(colX()); 270 -> colY(); else -> colX() }
    fun up(): DoubleArray = when (((screenRotationDeg % 360) + 360) % 360) { 90 -> colX(); 180 -> neg(colY()); 270 -> neg(colX()); else -> colY() }
    fun forward() = doubleArrayOf(-r[2].toDouble(), -r[5].toDouble(), -r[8].toDouble())

    /** Compass heading of the camera axis (0..360, clockwise from north) and elevation in degrees (+ = looking up). */
    fun headingDeg(): Double { val f = forward(); return normDeg(Math.toDegrees(atan2(f[0], f[1]))) }
    fun elevationDeg(): Double { val f = forward(); return Math.toDegrees(asin(f[2].coerceIn(-1.0, 1.0))) }

    /** World ENU unit vector -> camera-plane normalised coordinates (x right, y up) or null if behind the camera. */
    fun project(world: DoubleArray): Pair<Double, Double>? {
        val rt = right(); val up = up(); val fw = forward()
        val z = dot(world, fw)
        if (z <= 0.05) return null
        return Pair(dot(world, rt) / z, dot(world, up) / z)
    }

    /** Camera ray (x right, y up, 1 forward) -> world unit vector. */
    fun toWorld(xn: Double, yn: Double): DoubleArray {
        val rt = right(); val up = up(); val fw = forward()
        val v = DoubleArray(3) { rt[it] * xn + up[it] * yn + fw[it] }
        val l = sqrt(dot(v, v))
        return DoubleArray(3) { v[it] / l }
    }

    /** Unit vector from compass heading/elevation. */
    companion object {
        fun normDeg(d: Double): Double { var x = d % 360.0; if (x < 0) x += 360.0; return x }
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun fromHeadingElevation(headingDeg: Double, elevDeg: Double): DoubleArray {
            val h = Math.toRadians(headingDeg); val e = Math.toRadians(elevDeg)
            return doubleArrayOf(sin(h) * cos(e), cos(h) * cos(e), sin(e))
        }
        /**
         * Phone held upright in portrait, camera facing north, no roll.
         * R maps device axes to world ENU: X_dev -> East, Y_dev -> Up, Z_dev -> South (camera looks along -Z = North).
         */
        fun facingNorthUpright(): Orientation = Orientation(floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f))
    }
}

/** One decoded marker in the sensor image: id plus 4 corner points (x0,y0,...,x3,y3) in sensor-image pixels. */
class RawDetection(val markerId: Int, val corners: DoubleArray)

object TrackingConfig {
    // ALL THRESHOLDS ARE UNMEASURED DEFAULTS. They must be tuned on the real phones (see README "Real-device verification").
    const val FRESH_HIGH_MS = 250L
    const val FRESH_MS = 500L
    const val PREDICT_MS = 2000L
    const val EXPIRE_MS = 5000L
    const val HIGH_MIN_OBS = 3
    const val HIGH_MAX_REL_SIGMA = 0.20
    const val MEDIUM_MAX_REL_SIGMA = 0.40
    const val SMOOTH_ALPHA = 0.4
    const val JUMP_LOG_RATIO = 0.5       // > ~65% distance change in one step counts as an implausible jump
    const val JUMP_ACCEPT_AFTER = 3      // ...unless it persists for this many consecutive frames
    const val CORNER_PX_ERR = 1.5
    const val CALIB_REL_ERR = 0.03
    const val UNCALIB_REL_ERR = 0.08
    const val MIN_SIDE_PX = 6.0
    const val HIT_HALF_EXTENT_SIDES = 1.5 // hit area half-size in marker side lengths (marker is worn on the torso)
}

class TrackView(
    val markerId: Int, val distM: Double, val sigmaM: Double, val confidence: Confidence, val ageMs: Long,
    /** Centre in the UPRIGHT image, normalised 0..1 (u right, v down). Null if it is behind the camera. */
    val u: Double?, val v: Double?, val sidePx: Double, val predicted: Boolean, val observations: Int
)

class FrameResult(val accepted: List<Int>, val duplicates: Set<Int>, val rejectedJumps: List<Int>)

class Track(val markerId: Int) {
    var firstSeenMs = 0L
    var lastSeenMs = 0L
    var observations = 0
    var distM = 0.0
    var sigmaM = 0.0
    var worldDir = doubleArrayOf(0.0, 1.0, 0.0)
    var u = 0.5
    var v = 0.5
    var sidePx = 0.0
    var jumpStreak = 0
}

/**
 * Turns raw marker detections into smoothed tracks with distance, uncertainty and confidence.
 * Pure math, no Android types: unit-tested on the JVM.
 */
class TrackManager(var markerSizeM: Double, var intr: CameraIntrinsics) {
    private val tracks = HashMap<Int, Track>()

    fun reset() = tracks.clear()

    /** Rotate a sensor-image point into the upright (display) image. Returns upright (x,y) and upright dims via [dims]. */
    fun rotate(x: Double, y: Double, w: Int, h: Int, rotDeg: Int): Pair<Double, Double> = when (((rotDeg % 360) + 360) % 360) {
        90 -> Pair(h - y, x)
        180 -> Pair(w - x, h - y)
        270 -> Pair(y, w - x)
        else -> Pair(x, y)
    }

    fun uprightSize(w: Int, h: Int, rotDeg: Int): Pair<Int, Int> = if (((rotDeg % 360) + 360) % 360 % 180 == 90) Pair(h, w) else Pair(w, h)

    fun update(nowMs: Long, detections: List<RawDetection>, rotDeg: Int, orientation: Orientation?): FrameResult {
        val (uw, uh) = uprightSize(intr.imageW, intr.imageH, rotDeg)
        val seen = HashMap<Int, Int>()
        for (d in detections) seen[d.markerId] = (seen[d.markerId] ?: 0) + 1
        val dups = seen.filter { it.value > 1 }.keys // ambiguous: never silently assigned
        val accepted = ArrayList<Int>()
        val jumps = ArrayList<Int>()
        for (d in detections) {
            if (d.markerId in dups || d.corners.size < 8) continue
            val pts = Array(4) { rotate(d.corners[it * 2], d.corners[it * 2 + 1], intr.imageW, intr.imageH, rotDeg) }
            val edges = DoubleArray(4) { hypot(pts[(it + 1) % 4].first - pts[it].first, pts[(it + 1) % 4].second - pts[it].second) }
            val side = edges.average()
            if (side < TrackingConfig.MIN_SIDE_PX) continue
            val cx = pts.sumOf { it.first } / 4.0
            val cy = pts.sumOf { it.second } / 4.0
            val dist = intr.fPx * markerSizeM / side
            val skew = 1.0 - edges.min() / max(1e-6, edges.max())
            val rel = sqrt((TrackingConfig.CORNER_PX_ERR / side).pow(2) +
                (if (intr.calibrated) TrackingConfig.CALIB_REL_ERR else TrackingConfig.UNCALIB_REL_ERR).pow(2) + (0.3 * skew).pow(2))
            val t = tracks.getOrPut(d.markerId) { Track(d.markerId).also { it.firstSeenMs = nowMs } }
            if (t.observations >= 2 && abs(ln(dist / t.distM)) > TrackingConfig.JUMP_LOG_RATIO && t.jumpStreak < TrackingConfig.JUMP_ACCEPT_AFTER - 1) {
                t.jumpStreak++
                jumps.add(d.markerId)
                continue
            }
            val a = if (t.observations == 0 || t.jumpStreak >= TrackingConfig.JUMP_ACCEPT_AFTER - 1) 1.0 else TrackingConfig.SMOOTH_ALPHA
            t.jumpStreak = 0
            t.distM = if (t.observations == 0) dist else t.distM + a * (dist - t.distM)
            t.sigmaM = if (t.observations == 0) dist * rel else t.sigmaM + a * (dist * rel - t.sigmaM)
            t.u = cx / uw; t.v = cy / uh
            t.sidePx = side
            val xn = (cx - uw / 2.0) / intr.fPx
            val yn = -(cy - uh / 2.0) / intr.fPx
            if (orientation != null) t.worldDir = orientation.toWorld(xn, yn)
            t.lastSeenMs = nowMs
            t.observations++
            accepted.add(d.markerId)
        }
        // expire stale tracks
        val it = tracks.entries.iterator()
        while (it.hasNext()) if (nowMs - it.next().value.lastSeenMs > TrackingConfig.EXPIRE_MS) it.remove()
        return FrameResult(accepted, dups, jumps)
    }

    fun confidenceOf(t: Track, nowMs: Long): Confidence {
        val age = nowMs - t.lastSeenMs
        val rel = if (t.distM > 0) t.sigmaM / t.distM else 1.0
        return when {
            age > TrackingConfig.PREDICT_MS -> Confidence.LOST
            age > TrackingConfig.FRESH_MS -> Confidence.LOW
            t.observations >= TrackingConfig.HIGH_MIN_OBS && rel <= TrackingConfig.HIGH_MAX_REL_SIGMA && age <= TrackingConfig.FRESH_HIGH_MS -> Confidence.HIGH
            t.observations >= 2 && rel <= TrackingConfig.MEDIUM_MAX_REL_SIGMA -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
    }

    /** Current views. Unseen tracks are projected from their stored world direction with the live orientation (gyro assist). */
    fun views(nowMs: Long, rotDeg: Int, orientation: Orientation?): List<TrackView> {
        val (uw, uh) = uprightSize(intr.imageW, intr.imageH, rotDeg)
        val out = ArrayList<TrackView>(tracks.size)
        for (t in tracks.values) {
            val age = nowMs - t.lastSeenMs
            if (age > TrackingConfig.EXPIRE_MS) continue
            val conf = confidenceOf(t, nowMs)
            var u: Double? = t.u
            var v: Double? = t.v
            var predicted = false
            if (age > TrackingConfig.FRESH_MS) {
                predicted = true
                val p = orientation?.project(t.worldDir)
                if (p == null) { u = null; v = null } else {
                    u = 0.5 + intr.fPx * p.first / uw
                    v = 0.5 - intr.fPx * p.second / uh
                }
            }
            out.add(TrackView(t.markerId, t.distM, t.sigmaM, conf, age, u, v, t.sidePx, predicted, t.observations))
        }
        return out
    }
}

object Targeting {
    /**
     * Pick the tracked marker under the crosshair (screen centre = upright-image centre).
     * Only currently-observed (not predicted/lost) markers with at least MEDIUM confidence are hittable,
     * so the game never awards a hit on a stale position.
     */
    fun pick(views: List<TrackView>, uprightW: Int, uprightH: Int, hittable: (Int) -> Boolean): TrackView? {
        var best: TrackView? = null
        var bestScore = Double.MAX_VALUE
        for (t in views) {
            if (t.confidence.level < Confidence.MEDIUM.level || t.predicted || t.u == null || t.v == null) continue
            if (!hittable(t.markerId)) continue
            val dx = (t.u - 0.5) * uprightW
            val dy = (t.v - 0.5) * uprightH
            val half = t.sidePx * TrackingConfig.HIT_HALF_EXTENT_SIDES
            if (abs(dx) <= half && abs(dy) <= half) {
                val score = hypot(dx, dy) / max(1.0, half)
                if (score < bestScore) { bestScore = score; best = t }
            }
        }
        return best
    }
}
