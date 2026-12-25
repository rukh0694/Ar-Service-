package care

import care.core.*
import care.visual.*
import org.junit.Assert.*
import org.junit.Test

class SelfEnrollmentSTest {
    private fun descriptor(chestRgb: Int, legRgb: Int): AppearanceDescriptor {
        val cols = 16
        return AppearanceDescriptor.fromRegions(
            IntArray(cols * 16) { chestRgb }, IntArray(cols * 16) { legRgb }, cols,
            doubleArrayOf(0.55, 0.8, 0.7, 0.42, 1.0, 0.9)
        )!!
    }

    private fun views(chest: Int = 0xC02020, legs: Int = 0x202060) = listOf(
        RegistrationView.FRONT to descriptor(chest, legs),
        RegistrationView.BACK to descriptor(chest, legs),
        RegistrationView.LEFT to descriptor(chest, legs),
        RegistrationView.RIGHT to descriptor(chest, legs),
        RegistrationView.WALKING to descriptor(chest, legs)
    )

    @Test fun profileEncodeDecodePreservesMatching() {
        val now = 1_700_000_000_000L
        val pkg = SelfEnrollment.create(1, "ABCD", true, views(), now)!!
        assertTrue(pkg.length < 3000)
        val decoded = SelfEnrollment.decode(pkg)!!
        assertEquals(1, decoded.playerId)
        assertEquals(5, decoded.viewCount)
        assertTrue(decoded.isUsable(now + 1000, "abcd"))
        val bank = AppearanceBank()
        decoded.views.forEach { bank.put(1, it.first, it.second) }
        bank.put(2, RegistrationView.FRONT, descriptor(0x20C040, 0x101010))
        assertEquals(1, AppearanceMatcher.match(descriptor(0xC02020, 0x202060), bank, setOf(1, 2)).playerId)
    }

    @Test fun consentViewsExpiryAndTamperAreRejected() {
        val now = 1_700_000_000_000L
        assertNull(SelfEnrollment.create(1, "ABCD", false, views(), now))
        assertNull(SelfEnrollment.create(1, "ABCD", true, views().take(2), now))
        val pkg = SelfEnrollment.create(1, "ABCD", true, views(), now, ttlMs = 60_000)!!
        val decoded = SelfEnrollment.decode(pkg)!!
        assertFalse(decoded.isUsable(now + 61_000, "ABCD"))
        assertFalse(decoded.isUsable(now + 1000, "WXYZ"))
        val tampered = pkg.dropLast(2) + if (pkg.endsWith("00")) "11" else "00"
        assertNull(SelfEnrollment.decode(tampered))
    }

    @Test fun hostDistributesWithdrawsAndBlocksStartUntilShared() {
        val now = System.currentTimeMillis()
        val engine = HostEngine(MatchSettings(mode = MatchMode.FFA, idMode = IdMode.VISUAL, selfEnrollRequired = true), "ABCD")
        val host = engine.join("token-host-xxxxxxxx", "Host", now).id
        val guest = engine.join("token-guest-xxxxxxx", "Guest", now).id
        engine.handle(guest, Message.of(Proto.LOBBY, "ready" to true, "vconsent" to true), now)
        engine.handle(host, Message.of(Proto.LOBBY, "vconsent" to true), now)
        assertEquals("need_self_enrollment", engine.startMatch(now).error)

        val hostPkg = SelfEnrollment.create(host, "ABCD", true, views(), now)!!
        val out1 = engine.handle(host, Message.of(Proto.PROFILE, "pkg" to hostPkg), now + 2000)
        assertTrue(out1.any { it.to == Proto.ALL && it.msg.type == Proto.PROFILE_SYNC && it.msg.int("p") == host })
        assertEquals("need_self_enrollment", engine.startMatch(now + 2100).error)

        // Wrong sender cannot impersonate another player's profile.
        val guestPkg = SelfEnrollment.create(guest, "ABCD", true, views(0x20C040, 0x101010), now)!!
        val impersonate = engine.handle(host, Message.of(Proto.PROFILE, "pkg" to guestPkg), now + 4000)
        assertTrue(impersonate.any { it.msg.str("text").contains("player_mismatch") })

        val out2 = engine.handle(guest, Message.of(Proto.PROFILE, "pkg" to guestPkg), now + 6000)
        assertTrue(out2.any { it.to == Proto.ALL && it.msg.type == Proto.PROFILE_SYNC && it.msg.int("p") == guest })
        assertEquals(2, engine.selfProfileCount())
        assertEquals(2, engine.profileMessagesFor(guest).size)
        val snap = engine.snapshot(guest, now + 6100)
        val parsed = ClientMirror { now + 6200 }.also { it.myId = guest; it.apply(snap) }
        assertTrue(parsed.view!!.player(guest)!!.selfEnrolled)
        assertEquals(5, parsed.view!!.player(guest)!!.selfProfileViews)
        assertNull(engine.startMatch(now + 6200).error)

        // Withdrawal deletes profile, consent and broadcasts deletion.
        val withdraw = engine.handle(guest, Message.of(Proto.PROFILE_DELETE), now + 7000)
        assertTrue(withdraw.any { it.to == Proto.ALL && it.msg.type == Proto.PROFILE_SYNC && it.msg.bool("del") })
        assertFalse(engine.players[guest]!!.visualConsent)
        assertFalse(engine.players[guest]!!.selfEnrolled)
        assertEquals(1, engine.selfProfileCount())
    }

    @Test fun importedSimilarProfilesStillReturnUnknown() {
        val now = System.currentTimeMillis()
        val bank = AppearanceBank()
        for ((id, chest) in listOf(1 to 0x808080, 2 to 0x828282)) {
            val pkg = SelfEnrollment.create(id, "ABCD", true, views(chest, 0x202020), now)!!
            SelfEnrollment.decode(pkg)!!.views.forEach { bank.put(id, it.first, it.second) }
        }
        val m = AppearanceMatcher.match(descriptor(0x818181, 0x212121), bank, setOf(1, 2))
        assertNull(m.playerId)
        assertEquals("ambiguous_similar_players", m.reason)
    }

    @Test fun settingsCarrySelfEnrollmentPrimaryFlag() {
        val s = MatchSettings(idMode = IdMode.VISUAL, selfEnrollRequired = false)
        val parsed = MatchSettings.from(Message.of(Proto.SNAP, *s.toFields()))
        assertFalse(parsed.selfEnrollRequired)
        assertTrue(MatchSettings().selfEnrollRequired)
        assertEquals(4, Proto.VERSION)
    }
}
