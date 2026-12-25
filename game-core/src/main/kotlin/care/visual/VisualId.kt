package care.visual

import care.core.Confidence
import care.core.TrackView
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Marker-free visual participant matching (Milestone O).
 *
 * A real multi-person pose model in the app layer supplies person boxes and COCO-17 body
 * keypoints. This pure-Kotlin layer turns keypoint-defined chest/leg regions into an
 * appearance descriptor, matches it only against participants registered for the current
 * match, and tracks people through movement, crossing and temporary occlusion.
 *
 * No facial points, facial geometry or biometric template are used anywhere here. The
 * five head points emitted by COCO pose models are discarded by the app layer; the head
 * position shown by CARE is derived from the shoulders. A tracking ID is never treated as
 * proof of identity: identity requires repeated appearance evidence, a threshold and a
 * margin over the next candidate, otherwise the person remains UNKNOWN.
 */
object VisualConfig {
    const val ACCEPT = 0.74f
    const val MARGIN = 0.055f
    const val VOTES_NEEDED = 3
    const val VOTE_WINDOW = 5
    const val HIGH_SCORE = 0.86f
    const val FRESH_MS = 1200L
    const val PREDICT_MS = 2600L
    const val EXPIRE_MS = 6000L
    const val NOMINAL_HEIGHT_M = 1.70
    const val DIST_REL_SIGMA = 0.32
}

/** COCO body keypoint indices used by CARE. Indices 0..4 (head/face points) are never used. */
object BodyPoint {
    const val LEFT_SHOULDER = 5
    const val RIGHT_SHOULDER = 6
    const val LEFT_ELBOW = 7
    const val RIGHT_ELBOW = 8
    const val LEFT_WRIST = 9
    const val RIGHT_WRIST = 10
    const val LEFT_HIP = 11
    const val RIGHT_HIP = 12
    const val LEFT_KNEE = 13
    const val RIGHT_KNEE = 14
    const val LEFT_ANKLE = 15
    const val RIGHT_ANKLE = 16
    val USED = intArrayOf(5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
}

class BodyKeypoint(val x: Double, val y: Double, val score: Double)

class PersonBox(val x: Double, val y: Double, val w: Double, val h: Double, val score: Double = 0.0) {
    val cx get() = x + w / 2
    val cy get() = y + h / 2
    fun iou(o: PersonBox): Double {
        val x1 = max(x, o.x); val y1 = max(y, o.y)
        val x2 = min(x + w, o.x + o.w); val y2 = min(y + h, o.y + o.h)
        val inter = max(0.0, x2 - x1) * max(0.0, y2 - y1)
        val union = w * h + o.w * o.h - inter
        return if (union <= 0) 0.0 else inter / union
    }
}

enum class RegistrationView { FRONT, BACK, LEFT, RIGHT, WALKING }
enum class IdentityState { HIGH, MEDIUM, LOW, UNKNOWN, LOST }
enum class IdentitySource { NONE, APPEARANCE, TRACK }

/**
 * Appearance descriptor from keypoint-defined clothing regions.
 * Features: chest RGB histogram, leg RGB histogram, chest left/right pattern histograms,
 * luminance-gradient texture for chest and legs, and body proportions. It is deliberately
 * not a single clothing colour and contains no image or facial information.
 */
class AppearanceDescriptor(val features: FloatArray) {
    fun similarity(o: AppearanceDescriptor): Float {
        if (features.size != o.features.size) return 0f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in features.indices) {
            dot += features[i] * o.features[i]
            na += features[i] * features[i]
            nb += o.features[i] * o.features[i]
        }
        if (na <= 0 || nb <= 0) return 0f
        return (dot / sqrt(na * nb)).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        // chest 64 + legs 64 + chest-left 27 + chest-right 27 + texture 32 + proportions 6
        const val SIZE = 64 + 64 + 27 + 27 + 32 + 6

        /**
         * [chest] and [legs] are packed-RGB samples in row-major grids ([cols] wide).
         * [proportions] carries shoulder/box, hip/shoulder, torso/leg and aspect ratios.
         */
        fun fromRegions(
            chest: IntArray, legs: IntArray, cols: Int,
            proportions: DoubleArray = DoubleArray(0)
        ): AppearanceDescriptor? {
            if (cols < 4 || chest.size < cols * 4 || legs.size < cols * 4) return null
            val f = FloatArray(SIZE)
            fun hist(pixels: IntArray, base: Int, binsPerChannel: Int, weight: Float, leftOnly: Boolean? = null) {
                val rows = pixels.size / cols
                var count = 0
                for (r in 0 until rows) for (c in 0 until cols) {
                    if (leftOnly == true && c >= cols / 2) continue
                    if (leftOnly == false && c < cols / 2) continue
                    val p = pixels[r * cols + c]
                    val div = 256 / binsPerChannel
                    val rb = min(binsPerChannel - 1, ((p shr 16) and 0xFF) / div)
                    val gb = min(binsPerChannel - 1, ((p shr 8) and 0xFF) / div)
                    val bb = min(binsPerChannel - 1, (p and 0xFF) / div)
                    f[base + rb * binsPerChannel * binsPerChannel + gb * binsPerChannel + bb] += 1f
                    count++
                }
                if (count > 0) {
                    val n = binsPerChannel * binsPerChannel * binsPerChannel
                    for (i in 0 until n) f[base + i] = f[base + i] / count * weight
                }
            }
            hist(chest, 0, 4, 1.15f)
            hist(legs, 64, 4, 1.0f)
            hist(chest, 128, 3, 0.45f, leftOnly = true)
            hist(chest, 155, 3, 0.45f, leftOnly = false)
            fun texture(pixels: IntArray, base: Int, weight: Float) {
                val rows = pixels.size / cols
                var count = 0
                fun lum(p: Int) = 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)
                for (r in 0 until rows) for (c in 1 until cols) {
                    val g = abs(lum(pixels[r * cols + c]) - lum(pixels[r * cols + c - 1]))
                    f[base + min(15, (g / 16).toInt())] += 1f; count++
                }
                if (count > 0) for (i in 0 until 16) f[base + i] = f[base + i] / count * weight
            }
            texture(chest, 182, 0.35f)
            texture(legs, 198, 0.30f)
            for (i in 0 until 6) {
                val v = if (i < proportions.size) proportions[i] else 0.0
                f[214 + i] = (v.coerceIn(0.0, 2.0) * 0.12).toFloat()
            }
            return AppearanceDescriptor(f)
        }
    }
}

/** Current-match visual registrations. Memory-only; cleared on leave, match end or consent withdrawal. */
class AppearanceBank {
    private val byPlayer = HashMap<Int, MutableList<Pair<RegistrationView, AppearanceDescriptor>>>()
    @Synchronized fun put(playerId: Int, view: RegistrationView, d: AppearanceDescriptor) {
        val list = byPlayer.getOrPut(playerId) { ArrayList() }
        list.removeAll { it.first == view }
        list.add(view to d)
    }
    @Synchronized fun viewsOf(playerId: Int): List<Pair<RegistrationView, AppearanceDescriptor>> =
        byPlayer[playerId]?.toList() ?: emptyList()
    @Synchronized fun registeredIds(): Set<Int> = byPlayer.keys.toSet()
    @Synchronized fun isEmpty() = byPlayer.isEmpty()
    @Synchronized fun delete(playerId: Int) { byPlayer.remove(playerId) }
    @Synchronized fun clear() { byPlayer.clear() }
    @Synchronized fun retainOnly(allowed: Set<Int>): Set<Int> {
        val removed = byPlayer.keys.filter { it !in allowed }.toSet()
        removed.forEach { byPlayer.remove(it) }
        return removed
    }
}

class AppearanceMatch(val playerId: Int?, val score: Float, val margin: Float, val reason: String)

object AppearanceMatcher {
    fun match(d: AppearanceDescriptor, bank: AppearanceBank, candidates: Set<Int>): AppearanceMatch {
        var bestId: Int? = null; var best = 0f; var second = 0f
        for (id in candidates) {
            val views = bank.viewsOf(id)
            if (views.isEmpty()) continue
            // Average of the two best registered views is steadier than one lucky view.
            val scores = views.map { it.second.similarity(d) }.sortedDescending()
            val s = if (scores.size >= 2) (scores[0] * 0.65f + scores[1] * 0.35f) else scores[0]
            if (s > best) { second = best; best = s; bestId = id }
            else if (s > second) second = s
        }
        val margin = best - second
        return when {
            bestId == null -> AppearanceMatch(null, 0f, 0f, "not_registered")
            best < VisualConfig.ACCEPT -> AppearanceMatch(null, best, margin, "below_threshold")
            margin < VisualConfig.MARGIN -> AppearanceMatch(null, best, margin, "ambiguous_similar_players")
            else -> AppearanceMatch(bestId, best, margin, "ok")
        }
    }
}

class PersonDetection(
    val box: PersonBox,
    val keypoints: List<BodyKeypoint>,
    val descriptor: AppearanceDescriptor?
) {
    fun point(index: Int): BodyKeypoint? = keypoints.getOrNull(index)
    val usableKeypoints: Int get() = BodyPoint.USED.count { (keypoints.getOrNull(it)?.score ?: 0.0) >= 0.30 }
}

class VisualPersonView(
    val trackId: Int, val playerId: Int?, val state: IdentityState, val source: IdentitySource,
    val score: Float, val reason: String,
    val u: Double, val v: Double, val wN: Double, val hN: Double,
    val distM: Double, val sigmaM: Double, val ageMs: Long,
    val keypointsN: List<BodyKeypoint>
) {
    val hittable: Boolean get() = playerId != null &&
        (state == IdentityState.HIGH || state == IdentityState.MEDIUM)
}

private class Vote(val player: Int?, val score: Float)

private class VisualTrack(val id: Int) {
    var box: PersonBox = PersonBox(0.0, 0.0, 1.0, 1.0)
    var keypoints: List<BodyKeypoint> = emptyList()
    var descriptor: AppearanceDescriptor? = null
    var vx = 0.0; var vy = 0.0
    var lastMs = 0L
    var identity: Int? = null
    var source = IdentitySource.NONE
    var score = 0f
    var reason = ""
    val votes = ArrayDeque<Vote>()
}

/**
 * Multi-person tracker. Association combines predicted IoU, centre motion and appearance
 * similarity, which helps when players cross. A track may coast through occlusion and be
 * reacquired, but its identity still comes only from registered appearance evidence.
 */
class VisualTracker(private val bank: AppearanceBank, private val candidates: () -> Set<Int>) {
    private val tracks = ArrayList<VisualTrack>()
    private var nextId = 1

    fun reset() { tracks.clear() }
    val trackCount: Int get() = tracks.size

    @Synchronized fun update(nowMs: Long, dets: List<PersonDetection>) {
        val cand = candidates()
        val pairs = ArrayList<Triple<Double, Int, VisualTrack>>()
        for ((i, d) in dets.withIndex()) for (t in tracks) {
            val dt = max(0L, nowMs - t.lastMs) / 1000.0
            if (dt > VisualConfig.EXPIRE_MS / 1000.0) continue
            val predicted = PersonBox(t.box.x + t.vx * dt, t.box.y + t.vy * dt, t.box.w, t.box.h)
            val iou = d.box.iou(predicted)
            val diag = max(1.0, sqrt(d.box.w * d.box.w + d.box.h * d.box.h))
            val centreDist = sqrt((d.box.cx - predicted.cx) * (d.box.cx - predicted.cx) +
                (d.box.cy - predicted.cy) * (d.box.cy - predicted.cy)) / diag
            val appearance = if (d.descriptor != null && t.descriptor != null)
                d.descriptor.similarity(t.descriptor!!).toDouble() else 0.5
            val cost = iou * 0.55 + max(0.0, 1.0 - centreDist) * 0.25 + appearance * 0.20
            if (iou >= 0.08 || (centreDist < 0.85 && appearance > 0.72)) pairs.add(Triple(cost, i, t))
        }
        pairs.sortByDescending { it.first }
        val usedDet = HashSet<Int>(); val usedTrack = HashSet<Int>()
        val assigned = HashMap<Int, VisualTrack>()
        for ((_, i, t) in pairs) {
            if (i in usedDet || t.id in usedTrack) continue
            usedDet.add(i); usedTrack.add(t.id); assigned[i] = t
        }
        for ((i, d) in dets.withIndex()) {
            val t = assigned[i] ?: VisualTrack(nextId++).also { tracks.add(it) }
            val dt = max(1L, nowMs - t.lastMs) / 1000.0
            if (t.lastMs > 0 && dt < 2.0) {
                t.vx = 0.6 * t.vx + 0.4 * ((d.box.cx - t.box.cx) / dt)
                t.vy = 0.6 * t.vy + 0.4 * ((d.box.cy - t.box.cy) / dt)
            }
            t.box = d.box
            t.keypoints = d.keypoints
            if (d.descriptor != null) t.descriptor = d.descriptor
            t.lastMs = nowMs
            if (d.descriptor != null && cand.isNotEmpty() && !bank.isEmpty()) {
                val m = AppearanceMatcher.match(d.descriptor, bank, cand)
                t.votes.addLast(Vote(m.playerId, m.score))
                while (t.votes.size > VisualConfig.VOTE_WINDOW) t.votes.removeFirst()
                t.reason = m.reason
                recompute(t, cand)
            }
        }
        for (t in tracks) if (t.identity != null && t.identity !in cand) {
            t.identity = null; t.source = IdentitySource.NONE; t.score = 0f; t.votes.clear(); t.reason = "candidate_removed"
        }
        resolveDuplicates(nowMs)
        tracks.removeAll { nowMs - it.lastMs > VisualConfig.EXPIRE_MS }
    }

    private fun recompute(t: VisualTrack, cand: Set<Int>) {
        val counts = HashMap<Int, Int>()
        for (v in t.votes) v.player?.let { counts[it] = (counts[it] ?: 0) + 1 }
        val best = counts.maxByOrNull { it.value }
        if (best == null || best.value < VisualConfig.VOTES_NEEDED || best.key !in cand) {
            // Keep an established identity through a short ambiguous spell; the state
            // decay in views() still makes it LOW/LOST and non-hittable when stale.
            if (t.identity == null) { t.source = IdentitySource.NONE; t.score = 0f }
            return
        }
        val agree = t.votes.filter { it.player == best.key }
        t.identity = best.key
        t.source = IdentitySource.APPEARANCE
        t.score = agree.map { it.score }.average().toFloat()
    }

    private fun resolveDuplicates(nowMs: Long) {
        val vis = tracks.filter { it.identity != null && nowMs - it.lastMs <= VisualConfig.FRESH_MS }
            .groupBy { it.identity!! }
        for ((_, group) in vis) {
            if (group.size < 2) continue
            val sorted = group.sortedByDescending { it.score }
            if (sorted[0].score - sorted[1].score < VisualConfig.MARGIN) {
                for (t in sorted) { t.identity = null; t.source = IdentitySource.NONE; t.score = 0f; t.votes.clear(); t.reason = "duplicate_ambiguous" }
            } else {
                for (t in sorted.drop(1)) { t.identity = null; t.source = IdentitySource.NONE; t.score = 0f; t.votes.clear(); t.reason = "duplicate" }
            }
        }
    }

    private fun stateOf(t: VisualTrack, nowMs: Long): IdentityState {
        if (t.identity == null) return IdentityState.UNKNOWN
        val age = nowMs - t.lastMs
        return when {
            age > VisualConfig.PREDICT_MS -> IdentityState.LOST
            age > VisualConfig.FRESH_MS -> IdentityState.LOW
            t.score >= VisualConfig.HIGH_SCORE -> IdentityState.HIGH
            else -> IdentityState.MEDIUM
        }
    }

    @Synchronized fun views(nowMs: Long, uw: Int, uh: Int, focalPx: Double?): List<VisualPersonView> {
        val out = ArrayList<VisualPersonView>()
        for (t in tracks) {
            val age = nowMs - t.lastMs
            if (age > VisualConfig.EXPIRE_MS) continue
            val st = stateOf(t, nowMs)
            if (st == IdentityState.UNKNOWN && age > VisualConfig.FRESH_MS) continue
            val dt = age / 1000.0
            val px = t.box.x + t.vx * dt
            val py = t.box.y + t.vy * dt
            val dist = if (focalPx != null && t.box.h > 1.0)
                focalPx * VisualConfig.NOMINAL_HEIGHT_M / t.box.h else Double.NaN
            val kps = t.keypoints.map { BodyKeypoint((it.x + t.vx * dt) / uw, (it.y + t.vy * dt) / uh, it.score) }
            out.add(VisualPersonView(
                t.id, t.identity, st,
                if (st == IdentityState.LOW || st == IdentityState.LOST) IdentitySource.TRACK else t.source,
                t.score, t.reason,
                (px + t.box.w / 2) / uw, (py + t.box.h / 2) / uh, t.box.w / uw, t.box.h / uh,
                dist, if (dist.isNaN()) Double.NaN else dist * VisualConfig.DIST_REL_SIGMA, age, kps
            ))
        }
        return out
    }
}

object VisualTargets {
    fun toTrackViews(views: List<VisualPersonView>, uw: Int): List<TrackView> =
        views.filter { it.hittable && !it.distM.isNaN() }.map {
            TrackView(it.playerId!!, it.distM, it.sigmaM,
                if (it.state == IdentityState.HIGH) Confidence.HIGH else Confidence.MEDIUM,
                it.ageMs, it.u, it.v, it.wN * uw, it.ageMs > VisualConfig.FRESH_MS, 0)
        }
}
