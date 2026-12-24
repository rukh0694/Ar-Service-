package care

import care.core.AdaptiveQuality
import care.core.RollingStats
import org.junit.Assert.*
import org.junit.Test

class PerfITest {
    @Test fun rollingStatsPercentiles() {
        val s = RollingStats(100)
        for (i in 1..100) s.add(i.toDouble())
        assertEquals(50.5, s.mean(), 0.01)
        assertEquals(50.0, s.p50(), 1.0)
        assertEquals(95.0, s.p95(), 1.0)
        assertEquals(100, s.size())
    }

    @Test fun downgradesFastOnLoadAndHeat() {
        val q = AdaptiveQuality()
        assertEquals(0, q.update(0, 20.0, 30.0, 0))
        assertEquals(1, q.update(1000, 55.0, 30.0, 0))
        assertEquals(2, q.update(2000, 80.0, 30.0, 0))
        assertEquals(3, q.update(3000, 20.0, 30.0, 3)) // severe thermal
        assertEquals(4, q.analysisStride)
        assertFalse(q.effectsEnabled)
    }

    @Test fun upgradesSlowlyWithHysteresis() {
        val q = AdaptiveQuality()
        q.update(0, 120.0, 30.0, 0)
        assertEquals(3, q.level)
        // brief headroom must not bounce quality back up
        q.update(1000, 10.0, 30.0, 0)
        q.update(5000, 10.0, 30.0, 0)
        assertEquals(3, q.level)
        // sustained headroom steps up one level at a time
        q.update(9001, 10.0, 30.0, 0)
        assertEquals(2, q.level)
    }
}
