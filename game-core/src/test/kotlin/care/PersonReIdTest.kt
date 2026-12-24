package care

import care.face.*
import org.junit.Assert.*
import org.junit.Test

class PersonReIdTest {
    private fun descriptor(top: Int, bottom: Int): BodyDescriptor {
        val cols = 16; val rows = 32
        val px = IntArray(cols * rows) { i -> if (i / cols < rows / 2) top else bottom }
        return BodyDescriptor.fromSamples(px, cols, rows, 0.45)!!
    }
    private val redShirt = descriptor(0xC02020, 0x202040)
    private val blueShirt = descriptor(0x2040C0, 0x404040)

    @Test fun sameAppearanceMatchesDifferentDoesNot() {
        assertTrue(redShirt.similarity(descriptor(0xC02020, 0x202040)) > 0.95f)
        assertTrue(redShirt.similarity(blueShirt) < PersonConfig.ACCEPT)
    }

    @Test fun matcherRequiresThresholdAndMargin() {
        val bank = BodyBank()
        bank.put(1, BodyViewKind.BACK, redShirt)
        bank.put(2, BodyViewKind.BACK, blueShirt)
        val m = BodyMatcher.match(descriptor(0xC02020, 0x202040), bank, setOf(1, 2))
        assertEquals(1, m.playerId)
        val unknown = BodyMatcher.match(descriptor(0x20C040, 0xC0C020), bank, setOf(1, 2))
        assertNull(unknown.playerId)
        // two near-identical enrollments => ambiguous, never guessed
        bank.put(3, BodyViewKind.BACK, descriptor(0xC02020, 0x202040))
        val amb = BodyMatcher.match(descriptor(0xC02020, 0x202040), bank, setOf(1, 3))
        assertNull(amb.playerId)
        assertEquals("ambiguous_margin", amb.reason)
    }

    @Test fun trackerNeedsRepeatedVotesAndExpires() {
        val bank = BodyBank()
        bank.put(1, BodyViewKind.BACK, redShirt)
        val tr = PersonTracker(bank) { setOf(1) }
        val box = PersonBox(100.0, 50.0, 90.0, 200.0)
        tr.update(0, listOf(PersonDetection(box, redShirt)), emptyList())
        assertNull(tr.views(0, 640, 480, 500.0)[0].playerId) // one vote is not identity
        tr.update(200, listOf(PersonDetection(box, redShirt)), emptyList())
        tr.update(400, listOf(PersonDetection(box, redShirt)), emptyList())
        val v = tr.views(400, 640, 480, 500.0)[0]
        assertEquals(1, v.playerId)
        assertEquals(IdSource.BODY, v.source)
        assertTrue(v.hittable)
        // stale track decays and is not hittable, then expires
        val stale = tr.views(400 + PersonConfig.PREDICT_MS + 100, 640, 480, 500.0)
        assertTrue(stale.isEmpty() || !stale[0].hittable)
        assertTrue(tr.views(400 + PersonConfig.EXPIRE_MS + 100, 640, 480, 500.0).isEmpty())
    }

    @Test fun faceAnchorIdentifiesImmediatelyAndConsentRemovalClears() {
        val bank = BodyBank()
        var cand = setOf(7)
        val tr = PersonTracker(bank) { cand }
        val box = PersonBox(100.0, 50.0, 90.0, 200.0)
        tr.update(0, listOf(PersonDetection(box, null)), listOf(Triple(7, 145.0, 90.0)))
        val v = tr.views(0, 640, 480, 500.0)[0]
        assertEquals(7, v.playerId)
        assertEquals(IdSource.FACE, v.source)
        assertEquals(FaceState.HIGH, v.state)
        cand = emptySet()
        tr.update(200, listOf(PersonDetection(box, null)), emptyList())
        assertNull(tr.views(200, 640, 480, 500.0)[0].playerId)
    }

    @Test fun unknownPersonIsNeverHittable() {
        val bank = BodyBank()
        val tr = PersonTracker(bank) { setOf(1) }
        val box = PersonBox(0.0, 0.0, 90.0, 200.0)
        repeat(4) { tr.update(it * 200L, listOf(PersonDetection(box, blueShirt)), emptyList()) }
        val v = tr.views(600, 640, 480, 500.0)[0]
        assertNull(v.playerId)
        assertEquals(FaceState.UNKNOWN, v.state)
        assertFalse(v.hittable)
        assertTrue(PersonTargets.toTrackViews(listOf(v), 640).isEmpty())
    }

    @Test fun bodyBankConsentSyncDeletes() {
        val bank = BodyBank()
        bank.put(1, BodyViewKind.FRONT, redShirt)
        bank.put(2, BodyViewKind.BACK, blueShirt)
        val removed = bank.syncConsent(setOf(1))
        assertEquals(setOf(2), removed)
        assertTrue(bank.viewsOf(2).isEmpty())
    }
}
