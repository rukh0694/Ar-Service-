package care.core

/**
 * Milestone I performance instrumentation and adaptive quality.
 *
 * No phone measurements existed before this milestone, so instead of guessing
 * per-device tuning, CARE now measures analysis time, render rate and thermal
 * state on each phone and adapts vision workload with hysteresis. The measured
 * numbers are shown in the diagnostics overlay and support report so tuning for
 * the Realme C61 / vivo Y03 can be based on Ajmal's real results.
 */
class RollingStats(private val capacity: Int = 240) {
    private val values = DoubleArray(capacity)
    private var count = 0
    private var head = 0

    @Synchronized fun add(v: Double) {
        values[head] = v
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    @Synchronized fun size(): Int = count

    @Synchronized fun mean(): Double = if (count == 0) 0.0 else values.take(count).average()

    @Synchronized fun percentile(p: Double): Double {
        if (count == 0) return 0.0
        val sorted = values.take(count).sorted()
        val idx = ((p.coerceIn(0.0, 1.0) * (count - 1)).toInt()).coerceIn(0, count - 1)
        return sorted[idx]
    }

    fun p50(): Double = percentile(0.50)
    fun p95(): Double = percentile(0.95)
}

/** Quality levels: 0 full, 1 reduced, 2 low, 3 minimal. Higher = less vision work. */
class AdaptiveQuality {
    var level: Int = 0
        private set
    private var lastChangeMs = 0L
    private var goodSinceMs = 0L

    /** Analysis frame stride: process 1 of every N frames. */
    val analysisStride: Int get() = when (level) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 4 }
    /** Visual pose detection stride under load (MAX profile ignores downgrade). */
    val personEvery: Int get() = when (level) { 0 -> 3; 1 -> 4; 2 -> 6; else -> 8 }
    val effectsEnabled: Boolean get() = level <= 1

    /**
     * Feed current measurements. thermal: Android thermal status (0 none .. 3 severe+).
     * Downgrades are fast (protect frame rate/heat); upgrades need 8 s of headroom
     * so quality does not oscillate.
     */
    fun update(nowMs: Long, analysisMsEma: Double, renderFps: Double, thermal: Int): Int {
        val wanted = when {
            thermal >= 3 || analysisMsEma > 110.0 -> 3
            thermal >= 2 || analysisMsEma > 70.0 -> 2
            analysisMsEma > 45.0 || (renderFps in 1.0..19.0) -> 1
            else -> 0
        }
        if (wanted > level) {
            level = wanted
            lastChangeMs = nowMs
            goodSinceMs = 0L
        } else if (wanted < level) {
            if (goodSinceMs == 0L) goodSinceMs = nowMs
            if (nowMs - goodSinceMs >= 8000 && nowMs - lastChangeMs >= 8000) {
                level--
                lastChangeMs = nowMs
                goodSinceMs = nowMs
            }
        } else {
            goodSinceMs = 0L
        }
        return level
    }
}
