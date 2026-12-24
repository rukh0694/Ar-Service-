package care.face

import care.core.Confidence
import kotlin.math.sqrt

/**
 * ALL numeric thresholds in this package are UNMEASURED engineering defaults chosen conservatively
 * (the SFace authors' 1:1 verification threshold is cosine 0.363; this game does 1:N identification among
 * a few enrolled players, so it is deliberately stricter). They MUST be tuned with the real-device test plan.
 */
object FaceConfig {
    const val ACCEPT = 0.45f          // minimum cosine similarity to be considered a match at all
    const val HIGH = 0.60f            // mean agreeing-vote similarity for HIGH
    const val MARGIN = 0.08f          // best must beat the runner-up by this much, else AMBIGUOUS
    const val DUP_MARGIN = 0.05f      // two faces claiming one identity: if scores this close, reject both
    const val VOTE_WINDOW = 5
    const val VOTES_NEEDED = 3        // agreeing votes within the window to confirm an identity
    const val HIGH_VOTES = 4
    const val MIN_FACE_PX = 40.0      // smaller faces are not embedded (too little detail)
    const val MIN_DET_SCORE = 0.85
    const val MAX_YAW = 0.35          // nose offset / eye distance; beyond this the face is too turned to embed
    const val FRESH_MS = 500L
    const val PREDICT_MS = 2000L
    const val EXPIRE_MS = 5000L
    const val UNKNOWN_EMBED_MS = 350L // how often an unidentified face is (re)embedded
    const val VERIFY_EMBED_MS = 1200L // how often an identified face is re-verified
    const val MAX_EMBEDS_PER_FRAME = 2
    const val NOMINAL_FACE_WIDTH_M = 0.15  // assumption, NOT calibrated per person
    const val DIST_REL_SIGMA = 0.30        // honest large uncertainty for face-size distance
}

object FaceMath {
    fun normalize(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val n = sqrt(s).toFloat()
        return if (n < 1e-9f) v.copyOf() else FloatArray(v.size) { v[it] / n }
    }

    /** Cosine similarity of two (any) vectors; 0 when sizes differ or a vector is zero. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        if (na < 1e-12 || nb < 1e-12) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }
}

enum class FaceState(val label: String) {
    UNKNOWN("Unknown"), LOST("Lost"), LOW("Low"), MEDIUM("Medium"), HIGH("High");

    fun toConfidence(): Confidence = when (this) { HIGH -> Confidence.HIGH; MEDIUM -> Confidence.MEDIUM; LOW -> Confidence.LOW; else -> Confidence.LOST }
}

/**
 * In-memory templates (L2-normalised embeddings) of players who CONSENTED. Raw photos are never kept.
 * Only consented players can be in the bank: [syncConsent] removes everyone else immediately.
 */
class TemplateBank {
    private val map = HashMap<Int, MutableList<FloatArray>>()
    private val quality = HashMap<Int, Int>()
    private var consented: Set<Int> = emptySet()

    @Synchronized fun syncConsent(ids: Set<Int>): List<Int> {
        consented = ids.toSet()
        val removed = map.keys.filter { it !in consented }
        for (id in removed) delete(id)
        return removed
    }

    @Synchronized fun isConsented(id: Int) = id in consented

    /** Returns false (and stores nothing) if the player has not consented or no samples are given. */
    @Synchronized fun put(playerId: Int, samples: List<FloatArray>, qualityScore: Int): Boolean {
        if (playerId !in consented || samples.isEmpty()) return false
        map[playerId]?.let { wipe(it) }
        map[playerId] = samples.map { FaceMath.normalize(it) }.toMutableList()
        quality[playerId] = qualityScore
        return true
    }

    @Synchronized fun delete(id: Int) { map.remove(id)?.let { wipe(it) }; quality.remove(id) }
    @Synchronized fun clear() { map.values.forEach { wipe(it) }; map.clear(); quality.clear() }
    @Synchronized fun has(id: Int) = map.containsKey(id)
    @Synchronized fun enrolledIds(): Set<Int> = map.keys.toSet()
    @Synchronized fun qualityOf(id: Int): Int? = quality[id]
    @Synchronized fun sampleCount(id: Int) = map[id]?.size ?: 0
    @Synchronized fun isEmpty() = map.isEmpty()
    @Synchronized fun snapshot(): Map<Int, List<FloatArray>> = map.mapValues { e -> e.value.map { it.copyOf() } }

    /** Similarity of [emb] to player [id]: mean of the best (up to) 3 sample similarities; robust across poses. */
    @Synchronized fun score(id: Int, emb: FloatArray): Float {
        val s = map[id] ?: return -1f
        val e = FaceMath.normalize(emb)
        val sims = s.map { FaceMath.cosine(it, e) }.sortedDescending()
        val k = minOf(3, sims.size)
        return sims.take(k).sum() / k
    }

    private fun wipe(list: List<FloatArray>) { for (a in list) java.util.Arrays.fill(a, 0f) }
}

class MatchResult(val playerId: Int?, val score: Float, val second: Float, val reason: String)

object FaceMatcher {
    /** Never guesses: below threshold => unknown; too close to the runner-up => ambiguous. Only [candidates] are ever considered. */
    fun match(emb: FloatArray, bank: TemplateBank, candidates: Set<Int>): MatchResult {
        val scores = candidates.filter { bank.has(it) && bank.isConsented(it) }.map { Pair(it, bank.score(it, emb)) }.sortedByDescending { it.second }
        if (scores.isEmpty()) return MatchResult(null, 0f, 0f, "no_templates")
        val best = scores[0]
        val second = scores.getOrNull(1)?.second ?: -1f
        if (best.second < FaceConfig.ACCEPT) return MatchResult(null, best.second, second, "below_threshold")
        if (second > -1f && best.second - second < FaceConfig.MARGIN) return MatchResult(null, best.second, second, "ambiguous")
        return MatchResult(best.first, best.second, second, "ok")
    }
}

/** FaceRetention rules. Templates never outlive these limits. */
object FacePolicy {
    const val MAX_AGE_MS = 3L * 60 * 60 * 1000   // any stored template older than this is purged at startup
    fun purgeWhenMatchEnds(retention: care.core.FaceRetention) = retention == care.core.FaceRetention.MATCH_END
    /** Leaving the match / lobby / app always purges. */
    const val PURGE_ON_LEAVE = true
}
