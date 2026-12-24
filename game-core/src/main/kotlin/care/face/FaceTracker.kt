package care.face

import care.core.Confidence
import care.core.TrackView
import java.util.ArrayDeque
import kotlin.math.max
import kotlin.math.min

class Vote(val player: Int?, val score: Float)

class FaceTrack(val id: Int) {
    var x = 0.0; var y = 0.0; var w = 0.0; var h = 0.0
    var lm = DoubleArray(10)
    var det = 0.0
    var firstMs = 0L; var lastMs = 0L; var lastEmbedMs = 0L
    var obs = 0
    val votes = ArrayDeque<Vote>()
    var identity: Int? = null
    var idScore = 0f
    var idVotes = 0
    var consecutiveMiss = 0
    var reason = ""
    var geom: FaceGeometry? = null
    val live = LivenessGate()
}

class EmbedRequest(val detIndex: Int, val trackId: Int)

/** What the HUD needs for one visible face. [playerId] is null unless an enrolled, consented player was confidently identified. */
class FaceView(
    val trackId: Int, val playerId: Int?, val state: FaceState, val score: Float, val reason: String,
    val u: Double, val v: Double, val wN: Double, val hN: Double, val facePx: Double,
    val distM: Double, val sigmaM: Double, val liveness: Liveness, val ageMs: Long
) {
    /** Face-size distance is a rough estimate (nominal face width, uncalibrated): always flagged by the HUD. */
    val hittable: Boolean get() = playerId != null && state.level >= FaceState.MEDIUM.level && liveness != Liveness.SUSPECT
}

private val FaceState.level: Int get() = when (this) { FaceState.HIGH -> 3; FaceState.MEDIUM -> 2; FaceState.LOW -> 1; else -> 0 }

/**
 * Tracks faces across frames and turns per-frame embeddings into stable, conservative identities:
 *  - only [candidates] (consented, enrolled, not me) can ever be named;
 *  - an identity needs [FaceConfig.VOTES_NEEDED] agreeing votes out of the last [FaceConfig.VOTE_WINDOW];
 *  - two faces claiming the same identity => the weaker one is dropped, and both are dropped if scores are close;
 *  - embeddings are computed only for faces that are due (rate-limited), never every frame.
 * Two-phase API so the caller (Android layer) can run the expensive embedding model only on the faces that need it.
 */
class FaceTracker(private val bank: TemplateBank, private val candidates: () -> Set<Int>) {
    private val tracks = ArrayList<FaceTrack>()
    private var nextId = 1
    private var assigned = HashMap<Int, Int>() // detIndex -> trackId (current frame)
    /** 1.0 normal; larger when the phone is hot / slow: embedding intervals are multiplied by this. */
    @Volatile var loadFactor = 1.0

    fun reset() { tracks.clear(); assigned.clear() }
    val trackCount: Int get() = tracks.size

    @Synchronized fun begin(nowMs: Long, dets: List<FaceDetection>): List<EmbedRequest> {
        assigned = HashMap()
        val used = HashSet<Int>()
        // greedy association by IoU (largest overlap first)
        val pairs = ArrayList<Triple<Double, Int, FaceTrack>>()
        for ((i, d) in dets.withIndex()) for (t in tracks) {
            val iou = iou(d, t)
            if (iou >= 0.2) pairs.add(Triple(iou, i, t))
        }
        pairs.sortByDescending { it.first }
        val usedTracks = HashSet<Int>()
        for ((_, i, t) in pairs) {
            if (i in used || t.id in usedTracks) continue
            used.add(i); usedTracks.add(t.id); assigned[i] = t.id
            update(t, dets[i], nowMs)
        }
        for ((i, d) in dets.withIndex()) {
            if (i in used) continue
            val t = FaceTrack(nextId++)
            t.firstMs = nowMs
            tracks.add(t); assigned[i] = t.id
            update(t, d, nowMs)
        }
        // decide which detections need an embedding now (largest faces first, bounded per frame)
        val due = ArrayList<EmbedRequest>()
        val cand = candidates()
        if (cand.isNotEmpty() && !bank.isEmpty()) {
            for ((i, d) in dets.withIndex().sortedByDescending { it.value.w }) {
                val t = tracks.first { it.id == assigned[i] }
                if (!qualityOk(d, t.geom)) continue
                val interval = ((if (t.identity == null) FaceConfig.UNKNOWN_EMBED_MS else FaceConfig.VERIFY_EMBED_MS) * loadFactor).toLong()
                if (nowMs - t.lastEmbedMs >= interval) due.add(EmbedRequest(i, t.id))
                if (due.size >= FaceConfig.MAX_EMBEDS_PER_FRAME) break
            }
        }
        return due
    }

    private fun update(t: FaceTrack, d: FaceDetection, now: Long) {
        t.x = d.x; t.y = d.y; t.w = d.w; t.h = d.h; t.lm = d.lm; t.det = d.score
        t.lastMs = now; t.obs++
        t.geom = FaceGeometry.from(d)
        t.geom?.let { t.live.add(now, it, d.h) }
    }

    private fun qualityOk(d: FaceDetection, g: FaceGeometry?): Boolean =
        d.w >= FaceConfig.MIN_FACE_PX && d.score >= FaceConfig.MIN_DET_SCORE && (g == null || Math.abs(g.yaw) <= FaceConfig.MAX_YAW)

    /** [embeddings] maps trackId -> embedding for the requests returned by [begin]. */
    @Synchronized fun finish(nowMs: Long, embeddings: Map<Int, FloatArray>) {
        val cand = candidates()
        for ((tid, emb) in embeddings) {
            val t = tracks.firstOrNull { it.id == tid } ?: continue
            val r = FaceMatcher.match(emb, bank, cand)
            t.lastEmbedMs = nowMs
            t.votes.addLast(Vote(r.playerId, r.score))
            while (t.votes.size > FaceConfig.VOTE_WINDOW) t.votes.removeFirst()
            t.reason = r.reason
            recompute(t, cand)
        }
        for (t in tracks) if (t.identity != null && t.identity !in cand) clearIdentity(t, "candidate_removed")
        resolveDuplicates(nowMs)
        tracks.removeAll { nowMs - it.lastMs > FaceConfig.EXPIRE_MS }
    }

    private fun clearIdentity(t: FaceTrack, why: String) { t.identity = null; t.idScore = 0f; t.idVotes = 0; t.consecutiveMiss = 0; t.votes.clear(); t.reason = why }

    private fun recompute(t: FaceTrack, cand: Set<Int>) {
        val counts = HashMap<Int, Int>()
        for (v in t.votes) v.player?.let { counts[it] = (counts[it] ?: 0) + 1 }
        val best = counts.maxByOrNull { it.value }
        val newId = if (best != null && best.value >= FaceConfig.VOTES_NEEDED && best.key in cand) best.key else null
        if (newId == null) { t.identity = null; t.idScore = 0f; t.idVotes = 0; t.consecutiveMiss = 0; return }
        val agree = t.votes.filter { it.player == newId }
        val mean = agree.map { it.score }.average().toFloat()
        if (mean < FaceConfig.ACCEPT) { t.identity = null; t.idScore = 0f; t.idVotes = 0; return }
        t.identity = newId; t.idScore = mean; t.idVotes = agree.size
        var miss = 0
        for (v in t.votes.reversed()) { if (v.player == newId) break else miss++ }
        t.consecutiveMiss = miss
    }

    private fun resolveDuplicates(now: Long) {
        val vis = tracks.filter { it.identity != null && now - it.lastMs <= FaceConfig.FRESH_MS }.groupBy { it.identity!! }
        for ((_, group) in vis) {
            if (group.size < 2) continue
            val sorted = group.sortedByDescending { it.idScore }
            if (sorted[0].idScore - sorted[1].idScore < FaceConfig.DUP_MARGIN) {
                for (t in sorted) clearIdentity(t, "duplicate_ambiguous")
            } else {
                for (t in sorted.drop(1)) clearIdentity(t, "duplicate")
            }
        }
    }

    private fun stateOf(t: FaceTrack, now: Long): FaceState {
        val age = now - t.lastMs
        if (t.identity == null) return FaceState.UNKNOWN
        return when {
            age > FaceConfig.PREDICT_MS -> FaceState.LOST
            age > FaceConfig.FRESH_MS -> FaceState.LOW
            t.consecutiveMiss >= 2 -> FaceState.LOW
            t.idScore >= FaceConfig.HIGH && t.idVotes >= FaceConfig.HIGH_VOTES -> FaceState.HIGH
            else -> FaceState.MEDIUM
        }
    }

    @Synchronized fun views(nowMs: Long, uw: Int, uh: Int, focalPx: Double?): List<FaceView> {
        val out = ArrayList<FaceView>(tracks.size)
        for (t in tracks) {
            val age = nowMs - t.lastMs
            if (age > FaceConfig.EXPIRE_MS) continue
            val st = stateOf(t, nowMs)
            if (st == FaceState.UNKNOWN && age > FaceConfig.FRESH_MS) continue // do not keep drawing unidentified faces that left
            val dist = if (focalPx != null && t.w > 1.0) focalPx * FaceConfig.NOMINAL_FACE_WIDTH_M / t.w else Double.NaN
            out.add(FaceView(
                t.id, t.identity, st, t.idScore, t.reason, (t.x + t.w / 2) / uw, (t.y + t.h / 2) / uh, t.w / uw, t.h / uh, t.w,
                dist, if (dist.isNaN()) Double.NaN else dist * FaceConfig.DIST_REL_SIGMA, t.live.state(nowMs), age
            ))
        }
        return out
    }

    private fun iou(d: FaceDetection, t: FaceTrack): Double {
        val x1 = max(d.x, t.x); val y1 = max(d.y, t.y)
        val x2 = min(d.x + d.w, t.x + t.w); val y2 = min(d.y + d.h, t.y + t.h)
        val inter = max(0.0, x2 - x1) * max(0.0, y2 - y1)
        val u = d.w * d.h + t.w * t.h - inter
        return if (u <= 0) 0.0 else inter / u
    }
}

object FaceTargets {
    /**
     * Adapts identified faces to the existing marker targeting API (player id == marker id), so crosshair picking,
     * confidence gating and the hit claim path are exactly the same. The hit area is body-sized around the face.
     */
    fun toTrackViews(views: List<FaceView>, uw: Int, uh: Int): List<TrackView> = views.filter { it.playerId != null && !it.distM.isNaN() }.map {
        val conf = if (it.liveness == Liveness.SUSPECT) Confidence.LOW else it.state.toConfidence()
        TrackView(it.playerId!!, it.distM, it.sigmaM, conf, it.ageMs,
            it.u, it.v, it.facePx * 2.0, it.ageMs > FaceConfig.FRESH_MS, 0)
    }
}
