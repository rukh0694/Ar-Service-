package care

import care.core.*
import care.visual.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Logic tests for Visual ID matching/tracking with synthetic detections.
 * These verify decision rules only; they do not measure RTMO detection accuracy,
 * clothing-matching accuracy or phone performance.
 */
class VisualIdTest {
    private fun descriptor(chestRgb: Int, legRgb: Int, vary: Int = 0): AppearanceDescriptor {
        val cols = 16
        val chest = IntArray(cols * 16) { i ->
            val stripe = if ((i / cols + vary) % 5 == 0) 0x202020 else 0
            chestRgb xor stripe
        }
        val legs = IntArray(cols * 16) { legRgb }
        return AppearanceDescriptor.fromRegions(chest, legs, cols, doubleArrayOf(0.55, 0.8, 0.7, 0.42, 1.0, 0.9))!!
    }

    private fun bank(): AppearanceBank {
        val b = AppearanceBank()
        b.put(1, RegistrationView.FRONT, descriptor(0xC02020, 0x202060))
        b.put(1, RegistrationView.BACK, descriptor(0xB81E1E, 0x1E1E58))
        b.put(2, RegistrationView.FRONT, descriptor(0x20C040, 0x101010))
        b.put(2, RegistrationView.BACK, descriptor(0x1EB038, 0x181818))
        return b
    }

    private fun detection(x: Double, d: AppearanceDescriptor?, score: Double = 0.9): PersonDetection {
        val box = PersonBox(x, 80.0, 120.0, 360.0, score)
        val kps = (0 until 17).map { i ->
            when (i) {
                5 -> BodyKeypoint(x + 35, 150.0, 0.95); 6 -> BodyKeypoint(x + 85, 150.0, 0.95)
                7 -> BodyKeypoint(x + 20, 220.0, 0.9); 8 -> BodyKeypoint(x + 100, 220.0, 0.9)
                9 -> BodyKeypoint(x + 15, 290.0, 0.85); 10 -> BodyKeypoint(x + 105, 290.0, 0.85)
                11 -> BodyKeypoint(x + 42, 280.0, 0.95); 12 -> BodyKeypoint(x + 78, 280.0, 0.95)
                13 -> BodyKeypoint(x + 40, 360.0, 0.9); 14 -> BodyKeypoint(x + 80, 360.0, 0.9)
                15 -> BodyKeypoint(x + 38, 435.0, 0.85); 16 -> BodyKeypoint(x + 82, 435.0, 0.85)
                else -> BodyKeypoint(0.0, 0.0, 0.0)
            }
        }
        return PersonDetection(box, kps, d)
    }

    private fun tracker(b: AppearanceBank = bank()) = VisualTracker(b) { setOf(1, 2) }

    @Test fun clothingAppearanceComparisonMatchesRegisteredPlayer() {
        val m = AppearanceMatcher.match(descriptor(0xC02020, 0x202060), bank(), setOf(1, 2))
        assertEquals(1, m.playerId)
        assertTrue(m.score >= VisualConfig.ACCEPT)
    }

    @Test fun twoVisuallySimilarPlayersReturnUnknown() {
        val b = AppearanceBank()
        b.put(1, RegistrationView.FRONT, descriptor(0x808080, 0x202020))
        b.put(2, RegistrationView.FRONT, descriptor(0x828282, 0x222222))
        val m = AppearanceMatcher.match(descriptor(0x818181, 0x212121), b, setOf(1, 2))
        assertNull(m.playerId)
        assertEquals("ambiguous_similar_players", m.reason)
    }

    @Test fun unknownIdentityHandlingForUnregisteredAppearance() {
        val m = AppearanceMatcher.match(descriptor(0xE0E020, 0xE020E0), bank(), setOf(1, 2))
        assertNull(m.playerId)
    }

    @Test fun singleAndMultiplePersonTracking() {
        val tr = tracker()
        repeat(3) { tr.update(it * 200L, listOf(detection(100.0, descriptor(0xC02020, 0x202060)))) }
        var views = tr.views(400, 1280, 720, 900.0)
        assertEquals(1, views.size)
        assertEquals(1, views[0].playerId)
        assertTrue(views[0].hittable)

        val tr2 = tracker()
        repeat(3) {
            tr2.update(it * 200L, listOf(
                detection(100.0, descriptor(0xC02020, 0x202060)),
                detection(500.0, descriptor(0x20C040, 0x101010))
            ))
        }
        views = tr2.views(400, 1280, 720, 900.0)
        assertEquals(setOf(1, 2), views.mapNotNull { it.playerId }.toSet())
    }

    @Test fun frontBackAndSideViewsCanMatch() {
        val b = bank()
        // Back registration is a different descriptor instance but same clothing family.
        assertEquals(1, AppearanceMatcher.match(descriptor(0xB81E1E, 0x1E1E58), b, setOf(1, 2)).playerId)
        // Side view: narrower proportions, same chest/leg colours.
        val cols = 16
        val side = AppearanceDescriptor.fromRegions(
            IntArray(cols * 16) { 0xC02020 }, IntArray(cols * 16) { 0x202060 }, cols,
            doubleArrayOf(0.25, 0.9, 0.7, 0.22, 0.7, 0.85)
        )!!
        assertEquals(1, AppearanceMatcher.match(side, b, setOf(1, 2)).playerId)
    }

    @Test fun playersCrossingPathsKeepIdentities() {
        val tr = tracker()
        val red = descriptor(0xC02020, 0x202060)
        val green = descriptor(0x20C040, 0x101010)
        // Approach, cross, separate. Appearance + motion association must not swap IDs.
        val frames = listOf(
            100.0 to 700.0, 220.0 to 580.0, 340.0 to 460.0,
            460.0 to 340.0, 580.0 to 220.0, 700.0 to 100.0
        )
        frames.forEachIndexed { i, (rx, gx) ->
            tr.update(i * 250L, listOf(detection(rx, red), detection(gx, green)))
        }
        val views = tr.views(1250, 1280, 720, 900.0)
        val redView = views.first { it.playerId == 1 }
        val greenView = views.first { it.playerId == 2 }
        assertTrue(redView.u > greenView.u)
    }

    @Test fun temporaryOcclusionDecaysAndReentryRecovers() {
        val tr = tracker()
        val red = descriptor(0xC02020, 0x202060)
        repeat(3) { tr.update(it * 200L, listOf(detection(100.0, red))) }
        var view = tr.views(400 + VisualConfig.FRESH_MS + 100, 1280, 720, 900.0).single()
        assertEquals(IdentityState.LOW, view.state)
        assertFalse(view.hittable)
        view = tr.views(400 + VisualConfig.PREDICT_MS + 100, 1280, 720, 900.0).single()
        assertEquals(IdentityState.LOST, view.state)
        // Re-enter nearby with the same appearance: identity is recovered by evidence.
        repeat(3) { tr.update(3400L + it * 200L, listOf(detection(150.0, red))) }
        view = tr.views(3800, 1280, 720, 900.0).single()
        assertEquals(1, view.playerId)
        assertTrue(view.hittable)
    }

    @Test fun duplicateIdentityIsRejectedWhenAmbiguous() {
        val tr = tracker()
        val red = descriptor(0xC02020, 0x202060)
        repeat(3) {
            tr.update(it * 200L, listOf(detection(100.0, red), detection(600.0, red)))
        }
        val named = tr.views(400, 1280, 720, 900.0).filter { it.playerId == 1 }
        assertTrue("same identity must not be assigned to two people", named.size <= 1)
    }

    @Test fun visualConsentRequiredToStartAndHit() {
        val engine = HostEngine(MatchSettings(mode = MatchMode.FFA, idMode = IdMode.VISUAL, selfEnrollRequired = false), "ABCD")
        val now = 100_000L
        val host = engine.join("token-host-xxxxxxxx", "Host", now).id
        val guest = engine.join("token-guest-xxxxxxx", "Guest", now).id
        engine.handle(guest, Message.of(Proto.LOBBY, "ready" to true), now)
        assertEquals("need_visual_consent", engine.startMatch(now).error)
        engine.handle(host, Message.of(Proto.LOBBY, "vconsent" to true), now)
        engine.handle(guest, Message.of(Proto.LOBBY, "vconsent" to true), now)
        assertNull(engine.startMatch(now).error)
        engine.tick(now + 4000)
        // Withdrawal makes the player non-hittable by host validation.
        engine.handle(guest, Message.of(Proto.LOBBY, "vconsent" to false), now + 4100)
        val out = engine.handle(host, Message.of(Proto.FIRE, "seq" to 1L, "ts" to now + 4200, "slot" to 0, "target" to guest, "d10" to 50, "conf" to 3), now + 4200)
        val ack = out.first { it.to == host && it.msg.type == Proto.ACK }.msg
        assertEquals("not_consented", ack.str("why"))
    }

    @Test fun squadAndFfaSettingsCarryVisualMode() {
        for (mode in listOf(MatchMode.FFA, MatchMode.SQUAD)) {
            val s = MatchSettings(mode = mode, idMode = IdMode.VISUAL, visualMaxRangeM = 15)
            val parsed = MatchSettings.from(Message.of(Proto.SNAP, *s.toFields()))
            assertEquals(mode, parsed.mode)
            assertEquals(IdMode.VISUAL, parsed.idMode)
            assertEquals(15, parsed.visualMaxRangeM)
        }
    }
}
