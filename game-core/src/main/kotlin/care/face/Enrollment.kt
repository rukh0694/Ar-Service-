package care.face

import kotlin.math.abs

enum class Pose(val prompt: String) {
    FRONT("Look straight at the camera, neutral face"),
    FRONT_SMILE("Look straight ahead and smile"),
    SCREEN_LEFT("Slowly turn your head a little toward the LEFT side of the screen"),
    SCREEN_RIGHT("Slowly turn your head a little toward the RIGHT side of the screen"),
    UP("Tilt your chin up slightly"),
    DOWN("Tilt your chin down slightly")
}

enum class QualityLabel { GOOD, FAIR, POOR }
class EnrollQuality(val score: Int, val label: QualityLabel, val samples: Int, val poses: Int, val consistency: Float, val note: String)
class OfferResult(val accepted: Boolean, val reason: String)

/**
 * Guided enrollment of ONE consenting player on THIS phone. Only embeddings are kept; the caller never needs to keep an image.
 * The head-turn prompts are also a (weak) challenge: a single still photo cannot satisfy them.
 */
class EnrollmentSession(val playerId: Int) {
    companion object {
        const val MIN_SAMPLES = 6
        const val TARGET_SAMPLES = 10
        const val MAX_PER_POSE = 3
        const val MIN_FACE_PX = 70.0
        const val MIN_SCORE = 0.9
        const val DUPLICATE_SIM = 0.985f
        const val SAME_PERSON_MIN = 0.25f
        const val MIN_CONSISTENCY = 0.45f
        val ORDER = listOf(Pose.FRONT, Pose.SCREEN_LEFT, Pose.SCREEN_RIGHT, Pose.FRONT_SMILE, Pose.UP, Pose.DOWN)

        /** Classify head pose from landmark proxies. Thresholds unmeasured. */
        fun classify(g: FaceGeometry): Set<Pose> {
            val s = HashSet<Pose>()
            if (abs(g.yaw) <= 0.08 && g.pitch in 0.42..0.68) { s.add(Pose.FRONT); s.add(Pose.FRONT_SMILE) }
            if (g.yaw <= -0.13) s.add(Pose.SCREEN_LEFT)
            if (g.yaw >= 0.13) s.add(Pose.SCREEN_RIGHT)
            if (g.pitch < 0.40 && abs(g.yaw) < 0.25) s.add(Pose.UP)
            if (g.pitch > 0.72 && abs(g.yaw) < 0.25) s.add(Pose.DOWN)
            return s
        }
    }

    private class Sample(val emb: FloatArray, val pose: Pose, val det: Double)
    private val samples = ArrayList<Sample>()
    val sampleCount: Int get() = samples.size
    private val perPose = HashMap<Pose, Int>()

    fun nextPose(): Pose? = ORDER.firstOrNull { (perPose[it] ?: 0) < (if (it == Pose.FRONT) 2 else 1) }

    /** Offer one embedding. Rejected samples return a human-readable reason for the on-screen hint. */
    fun offer(embedding: FloatArray, det: FaceDetection): OfferResult {
        val g = FaceGeometry.from(det) ?: return OfferResult(false, "face landmarks unclear")
        if (det.w < MIN_FACE_PX) return OfferResult(false, "move closer")
        if (det.score < MIN_SCORE) return OfferResult(false, "face not clear - improve lighting")
        val e = FaceMath.normalize(embedding)
        if (samples.isNotEmpty()) {
            val centroid = centroid()
            if (FaceMath.cosine(centroid, e) < SAME_PERSON_MIN) return OfferResult(false, "different person in view")
            if (samples.any { FaceMath.cosine(it.emb, e) >= DUPLICATE_SIM }) return OfferResult(false, "move or change expression")
        }
        val want = nextPose()
        val poses = classify(g)
        val pose = when {
            want != null && want in poses -> want
            else -> ORDER.firstOrNull { it in poses && (perPose[it] ?: 0) < MAX_PER_POSE && it != Pose.FRONT_SMILE } ?: return OfferResult(false, "hold the requested pose")
        }
        if ((perPose[pose] ?: 0) >= MAX_PER_POSE) return OfferResult(false, "that angle is done - follow the next prompt")
        samples.add(Sample(e, pose, det.score))
        perPose[pose] = (perPose[pose] ?: 0) + 1
        return OfferResult(true, "ok")
    }

    private fun centroid(): FloatArray {
        val dim = samples[0].emb.size
        val c = FloatArray(dim)
        for (s in samples) for (i in 0 until dim) c[i] += s.emb[i]
        return FaceMath.normalize(c)
    }

    private fun consistency(): Float {
        if (samples.size < 2) return 0f
        val c = centroid()
        return samples.map { FaceMath.cosine(it.emb, c) }.average().toFloat()
    }

    fun isComplete(): Boolean {
        val q = quality()
        return samples.size >= MIN_SAMPLES && distinctPoses() >= 4 && Pose.FRONT in perPose.keys && q.label != QualityLabel.POOR
    }

    private fun distinctPoses() = perPose.keys.size

    fun quality(): EnrollQuality {
        val n = samples.size
        val poses = distinctPoses()
        val cons = consistency()
        val det = if (n == 0) 0.0 else samples.map { it.det }.average()
        val countPart = minOf(1.0, n / TARGET_SAMPLES.toDouble())
        val posePart = minOf(1.0, poses / 5.0)
        val consPart = if (n < 2) 0.0 else minOf(1.0, maxOf(0.0, (cons - 0.3) / 0.4))
        val detPart = minOf(1.0, maxOf(0.0, (det - 0.8) / 0.19))
        val score = (100 * (0.35 * countPart + 0.30 * posePart + 0.25 * consPart + 0.10 * detPart)).toInt()
        val label = when {
            n < MIN_SAMPLES || poses < 3 || (n >= 2 && cons < MIN_CONSISTENCY) -> QualityLabel.POOR
            score >= 75 -> QualityLabel.GOOD
            else -> QualityLabel.FAIR
        }
        val note = when {
            n < MIN_SAMPLES -> "need at least $MIN_SAMPLES samples"
            poses < 3 -> "need more head angles"
            n >= 2 && cons < MIN_CONSISTENCY -> "samples look inconsistent - retake"
            else -> "ok"
        }
        return EnrollQuality(score, label, n, poses, cons, note)
    }

    /** Embeddings to store. Empty unless the enrollment succeeded. */
    fun result(): List<FloatArray> = if (isComplete()) samples.map { it.emb.copyOf() } else emptyList()

    fun clear() { for (s in samples) java.util.Arrays.fill(s.emb, 0f); samples.clear(); perPose.clear() }
}
