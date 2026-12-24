package care.face

import care.core.Confidence
import care.core.TrackView
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Milestone D: marker-free person identification for views where no face is visible.
 *
 * Pipeline: a real person detector (OpenCV HOG people detector, app layer) finds body boxes;
 * each box is turned into an appearance descriptor here; descriptors are matched against
 * consented body-view enrollments; a multi-object tracker fuses body evidence with face
 * identity anchors. Nothing here invents an identity: below threshold, without margin over
 * the second candidate, or without repeated agreeing votes, the result is UNKNOWN.
 *
 * The descriptor is deliberately more than clothing colour: spatial colour histograms for
 * upper/lower/left/right body regions, a luminance-gradient (texture) histogram, and body
 * proportions. Thresholds are UNCALIBRATED starting values; they must be measured on the
 * target phones before any accuracy claim is made (see docs/PHONE_TEST_PLAN_D.md).
 */
object PersonConfig {
    const val ACCEPT = 0.72f          // minimum descriptor similarity to vote for an identity
    const val MARGIN = 0.06f          // required lead over the second-best candidate
    const val VOTES_NEEDED = 3
    const val VOTE_WINDOW = 5
    const val HIGH_SCORE = 0.85f
    const val FRESH_MS = 900L
    const val PREDICT_MS = 1800L
    const val EXPIRE_MS = 3000L
    const val NOMINAL_HEIGHT_M = 1.70
    const val DIST_REL_SIGMA = 0.30
}

enum class BodyViewKind { FRONT, BACK, LEFT, RIGHT, WALKING, FACE_ANCHOR }

enum class IdSource { NONE, FACE, BODY, TRACK }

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
    fun contains(px: Double, py: Double, padFrac: Double = 0.15): Boolean =
        px >= x - w * padFrac && px <= x + w * (1 + padFrac) && py >= y - h * padFrac && py <= y + h * (1 + padFrac)
}

/**
 * Appearance descriptor built from sampled pixels of a body box.
 * Input pixels are packed RGB ints in row-major order for a [cols]x[rows] sample grid
 * taken from inside the box (app layer samples the camera frame; no image is stored).
 */
class BodyDescriptor(val features: FloatArray) {
    fun similarity(o: BodyDescriptor): Float {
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
        // 4 regions x (4x4x4 RGB histogram) + 16 gradient bins + 2 proportions
        const val SIZE = 4 * 64 + 16 + 2

        fun fromSamples(pixels: IntArray, cols: Int, rows: Int, boxAspect: Double): BodyDescriptor? {
            if (cols < 4 || rows < 8 || pixels.size < cols * rows) return null
            val f = FloatArray(SIZE)
            fun region(r: Int, c: Int): Int {
                val upper = r < rows / 2
                val left = c < cols / 2
                return when { upper && left -> 0; upper -> 1; left -> 2; else -> 3 }
            }
            var counts = IntArray(4)
            for (r in 0 until rows) for (c in 0 until cols) {
                val p = pixels[r * cols + c]
                val reg = region(r, c)
                val rb = ((p shr 16) and 0xFF) / 64
                val gb = ((p shr 8) and 0xFF) / 64
                val bb = (p and 0xFF) / 64
                f[reg * 64 + rb * 16 + gb * 4 + bb] += 1f
                counts[reg]++
            }
            for (reg in 0 until 4) {
                if (counts[reg] == 0) continue
                for (i in 0 until 64) f[reg * 64 + i] = f[reg * 64 + i] / counts[reg]
            }
            // texture: horizontal luminance gradient magnitude histogram
            val gBase = 4 * 64
            var gCount = 0
            fun lum(p: Int) = (0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF))
            for (r in 0 until rows) for (c in 1 until cols) {
                val g = abs(lum(pixels[r * cols + c]) - lum(pixels[r * cols + c - 1]))
                val bin = min(15, (g / 16).toInt())
                f[gBase + bin] += 1f; gCount++
            }
            if (gCount > 0) for (i in 0 until 16) f[gBase + i] = f[gBase + i] / gCount * 0.5f
            // proportions (weak features, small weight)
            f[SIZE - 2] = (boxAspect.coerceIn(0.15, 0.9) * 0.25).toFloat()
            f[SIZE - 1] = 0.1f
            return BodyDescriptor(f)
        }
    }
}

/** Consented body-view enrollments, per player. Memory-only; deleted with face templates. */
class BodyBank {
    private val byPlayer = HashMap<Int, MutableList<Pair<BodyViewKind, BodyDescriptor>>>()
    @Synchronized fun put(playerId: Int, kind: BodyViewKind, d: BodyDescriptor) {
        val list = byPlayer.getOrPut(playerId) { ArrayList() }
        list.removeAll { it.first == kind }
        list.add(kind to d)
    }
    @Synchronized fun viewsOf(playerId: Int): List<Pair<BodyViewKind, BodyDescriptor>> =
        byPlayer[playerId]?.toList() ?: emptyList()
    @Synchronized fun enrolledIds(): Set<Int> = byPlayer.keys.toSet()
    @Synchronized fun isEmpty() = byPlayer.isEmpty()
    @Synchronized fun delete(playerId: Int) { byPlayer.remove(playerId) }
    @Synchronized fun clear() { byPlayer.clear() }
    @Synchronized fun syncConsent(consented: Set<Int>): Set<Int> {
        val removed = byPlayer.keys.filter { it !in consented }.toSet()
        removed.forEach { byPlayer.remove(it) }
        return removed
    }
}

class BodyMatch(val playerId: Int?, val score: Float, val margin: Float, val reason: String)

object BodyMatcher {
    /** Best enrolled candidate wins only with threshold + margin; otherwise UNKNOWN. */
    fun match(d: BodyDescriptor, bank: BodyBank, candidates: Set<Int>): BodyMatch {
        var bestId: Int? = null; var best = 0f; var second = 0f
        for (id in candidates) {
            val views = bank.viewsOf(id)
            if (views.isEmpty()) continue
            val s = views.maxOf { it.second.similarity(d) }
            if (s > best) { second = best; best = s; bestId = id }
            else if (s > second) second = s
        }
        val margin = best - second
        return when {
            bestId == null -> BodyMatch(null, 0f, 0f, "no_body_enrollment")
            best < PersonConfig.ACCEPT -> BodyMatch(null, best, margin, "below_threshold")
            margin < PersonConfig.MARGIN -> BodyMatch(null, best, margin, "ambiguous_margin")
            else -> BodyMatch(bestId, best, margin, "ok")
        }
    }
}

class PersonDetection(val box: PersonBox, val descriptor: BodyDescriptor?)

class PersonView(
    val trackId: Int, val playerId: Int?, val state: FaceState, val source: IdSource,
    val score: Float, val reason: String,
    val u: Double, val v: Double, val wN: Double, val hN: Double,
    val distM: Double, val sigmaM: Double, val ageMs: Long
) {
    val hittable: Boolean get() = playerId != null &&
        (state == FaceState.HIGH || state == FaceState.MEDIUM)
}

private class PersonTrack(val id: Int) {
    var box: PersonBox = PersonBox(0.0, 0.0, 1.0, 1.0)
    var vx = 0.0; var vy = 0.0
    var lastMs = 0L
    var identity: Int? = null
    var source = IdSource.NONE
    var score = 0f
    var reason = ""
    var faceAnchoredUntil = 0L
    val votes = ArrayDeque<Vote>()
}

/**
 * Unified person tracker: associates body detections by IoU + constant-velocity prediction,
 * anchors identity from confident face recognition inside the box, and otherwise requires
 * repeated agreeing body-descriptor votes. Tracking alone never creates an identity; a
 * track that loses evidence decays HIGH -> MEDIUM -> LOW -> LOST -> removed, and LOW/LOST
 * are not hittable.
 */
class PersonTracker(private val bank: BodyBank, private val candidates: () -> Set<Int>) {
    private val tracks = ArrayList<PersonTrack>()
    private var nextId = 1

    fun reset() { tracks.clear() }
    val trackCount: Int get() = tracks.size

    /**
     * [faceAnchors] are confident face identities as (playerId, centreXpx, centreYpx, score).
     */
    @Synchronized fun update(nowMs: Long, dets: List<PersonDetection>, faceAnchors: List<Triple<Int, Double, Double>>) {
        val cand = candidates()
        // association: predicted IoU, greedy best-first
        val pairs = ArrayList<Triple<Double, Int, PersonTrack>>()
        for ((i, d) in dets.withIndex()) for (t in tracks) {
            val dt = (nowMs - t.lastMs) / 1000.0
            val predicted = PersonBox(t.box.x + t.vx * dt, t.box.y + t.vy * dt, t.box.w, t.box.h)
            val iou = d.box.iou(predicted)
            if (iou >= 0.15) pairs.add(Triple(iou, i, t))
        }
        pairs.sortByDescending { it.first }
        val usedDet = HashSet<Int>(); val usedTrack = HashSet<Int>()
        val assigned = HashMap<Int, PersonTrack>()
        for ((_, i, t) in pairs) {
            if (i in usedDet || t.id in usedTrack) continue
            usedDet.add(i); usedTrack.add(t.id); assigned[i] = t
        }
        for ((i, d) in dets.withIndex()) {
            val t = assigned[i] ?: PersonTrack(nextId++).also { tracks.add(it) }
            val dt = max(1L, nowMs - t.lastMs) / 1000.0
            if (t.lastMs > 0) {
                t.vx = 0.6 * t.vx + 0.4 * ((d.box.cx - t.box.cx) / dt)
                t.vy = 0.6 * t.vy + 0.4 * ((d.box.cy - t.box.cy) / dt)
            }
            t.box = d.box
            t.lastMs = nowMs
            // face anchor inside this body box is the strongest evidence
            val anchor = faceAnchors.firstOrNull { it.first in cand && d.box.contains(it.second, it.third) }
            if (anchor != null) {
                t.identity = anchor.first
                t.source = IdSource.FACE
                t.score = max(t.score, 0.9f)
                t.faceAnchoredUntil = nowMs + PersonConfig.PREDICT_MS
                t.reason = "face_anchor"
                t.votes.clear()
            } else if (d.descriptor != null && cand.isNotEmpty() && !bank.isEmpty()) {
                val m = BodyMatcher.match(d.descriptor, bank, cand)
                t.votes.addLast(Vote(m.playerId, m.score))
                while (t.votes.size > PersonConfig.VOTE_WINDOW) t.votes.removeFirst()
                t.reason = m.reason
                recompute(t, cand, nowMs)
            }
        }
        for (t in tracks) if (t.identity != null && t.identity !in cand) {
            t.identity = null; t.source = IdSource.NONE; t.score = 0f; t.votes.clear(); t.reason = "candidate_removed"
        }
        resolveDuplicates(nowMs)
        tracks.removeAll { nowMs - it.lastMs > PersonConfig.EXPIRE_MS }
    }

    private fun recompute(t: PersonTrack, cand: Set<Int>, nowMs: Long) {
        if (nowMs < t.faceAnchoredUntil && t.identity != null) return // keep face identity while fresh
        val counts = HashMap<Int, Int>()
        for (v in t.votes) v.player?.let { counts[it] = (counts[it] ?: 0) + 1 }
        val best = counts.maxByOrNull { it.value }
        if (best == null || best.value < PersonConfig.VOTES_NEEDED || best.key !in cand) {
            if (t.source != IdSource.FACE) { t.identity = null; t.source = IdSource.NONE; t.score = 0f }
            return
        }
        val agree = t.votes.filter { it.player == best.key }
        t.identity = best.key
        t.source = IdSource.BODY
        t.score = agree.map { it.score }.average().toFloat()
    }

    private fun resolveDuplicates(nowMs: Long) {
        val vis = tracks.filter { it.identity != null && nowMs - it.lastMs <= PersonConfig.FRESH_MS }
            .groupBy { it.identity!! }
        for ((_, group) in vis) {
            if (group.size < 2) continue
            val sorted = group.sortedWith(compareByDescending<PersonTrack> { it.source == IdSource.FACE }
                .thenByDescending { it.score })
            if (sorted[0].source != IdSource.FACE && sorted[0].score - sorted[1].score < PersonConfig.MARGIN) {
                for (t in sorted) { t.identity = null; t.source = IdSource.NONE; t.score = 0f; t.votes.clear(); t.reason = "duplicate_ambiguous" }
            } else {
                for (t in sorted.drop(1)) { t.identity = null; t.source = IdSource.NONE; t.score = 0f; t.votes.clear(); t.reason = "duplicate" }
            }
        }
    }

    private fun stateOf(t: PersonTrack, nowMs: Long): FaceState {
        if (t.identity == null) return FaceState.UNKNOWN
        val age = nowMs - t.lastMs
        return when {
            age > PersonConfig.PREDICT_MS -> FaceState.LOST
            age > PersonConfig.FRESH_MS -> FaceState.LOW
            t.source == IdSource.FACE -> FaceState.HIGH
            t.score >= PersonConfig.HIGH_SCORE -> FaceState.HIGH
            else -> FaceState.MEDIUM
        }
    }

    @Synchronized fun views(nowMs: Long, uw: Int, uh: Int, focalPx: Double?): List<PersonView> {
        val out = ArrayList<PersonView>()
        for (t in tracks) {
            val age = nowMs - t.lastMs
            if (age > PersonConfig.EXPIRE_MS) continue
            val st = stateOf(t, nowMs)
            if (st == FaceState.UNKNOWN && age > PersonConfig.FRESH_MS) continue
            val dist = if (focalPx != null && t.box.h > 1.0)
                focalPx * PersonConfig.NOMINAL_HEIGHT_M / t.box.h else Double.NaN
            out.add(PersonView(
                t.id, t.identity, st,
                if (st == FaceState.LOW || st == FaceState.LOST) IdSource.TRACK else t.source,
                t.score, t.reason,
                t.box.cx / uw, t.box.cy / uh, t.box.w / uw, t.box.h / uh,
                dist, if (dist.isNaN()) Double.NaN else dist * PersonConfig.DIST_REL_SIGMA, age
            ))
        }
        return out
    }
}

object PersonTargets {
    /** Adapts identified persons to the existing targeting API. LOW/LOST/UNKNOWN are never hittable. */
    fun toTrackViews(views: List<PersonView>, uw: Int): List<TrackView> =
        views.filter { it.hittable && !it.distM.isNaN() }.map {
            TrackView(it.playerId!!, it.distM, it.sigmaM,
                if (it.state == FaceState.HIGH) Confidence.HIGH else Confidence.MEDIUM,
                it.ageMs, it.u, it.v, it.wN * uw, it.ageMs > PersonConfig.FRESH_MS, 0)
        }
}
