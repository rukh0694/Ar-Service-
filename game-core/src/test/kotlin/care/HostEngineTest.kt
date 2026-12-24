package care

import care.core.*
import org.junit.Assert.*
import org.junit.Test

private class Sim(settings: MatchSettings = MatchSettings(mode = MatchMode.SQUAD, scoreLimit = 3, respawnSec = 5), n: Int = 3) {
    var now = 100_000L
    val e = HostEngine(settings, "ABCD")
    val seq = IntArray(24)
    val ids = ArrayList<Int>()
    val out = ArrayList<Outbound>()

    init { for (i in 0 until n) ids.add(e.join("token-$i-xxxxxxxx", "P$i", now).id) }

    fun lobby(id: Int, vararg kv: Pair<String, Any>) { e.handle(id, Message.of(Proto.LOBBY, *kv), now) }
    fun start(requireReady: Boolean = false): String? {
        val r = e.startMatch(now, requireReady); out.addAll(r.out); now += 4000; out.addAll(e.tick(now)); return r.error
    }
    fun advance(ms: Long) { var left = ms; while (left > 0) { val st = minOf(250L, left); now += st; left -= st; out.addAll(e.tick(now)) } }
    fun fire(from: Int, target: Int, distM: Double, conf: Int = 3, slot: Int = 0, ts: Long = now, seqOverride: Long? = null): Message {
        val s = seqOverride ?: (++seq[from]).toLong()
        val o = e.handle(from, Message.of(Proto.FIRE, "seq" to s, "ts" to ts, "slot" to slot, "target" to target, "d10" to (distM * 10).toInt(), "conf" to conf), now)
        out.addAll(o)
        return o.first { it.to == from && it.msg.type == Proto.ACK }.msg
    }
    fun send(from: Int, type: String, vararg kv: Pair<String, Any>): List<Outbound> {
        val o = e.handle(from, Message.of(type, "seq" to (++seq[from]).toLong(), "ts" to now, *kv), now); out.addAll(o); return o
    }
    fun ofType(t: String) = out.filter { it.msg.type == t }
    fun p(id: Int) = e.players[id]!!
}

class HostEngineTest {
    @Test fun teamsAreBalancedAndStartNeedsReadyPlayers() {
        val s = Sim(n = 4)
        assertEquals(listOf(1, 2, 1, 2), s.ids.map { s.p(it).team })
        s.e.setHostReady(true)
        assertEquals("not_all_ready", s.e.startMatch(s.now).error)
        for (i in 1..3) s.lobby(i, "ready" to true)
        assertNull(s.e.startMatch(s.now).error)
        assertEquals(Phase.RUNNING, s.e.phase)
    }

    @Test fun startNeedsTwoTeamsInSquadMode() {
        val s = Sim(n = 2)
        s.e.assignTeam(1, 1)
        assertEquals("need_two_teams", s.e.startMatch(s.now, false).error)
    }

    @Test fun rifleHitAppliesDistanceFalloffAndAmmoDecrements() {
        val s = Sim(); s.start()
        val ack = s.fire(1, 0, 60.0)
        assertTrue(ack.bool("ok")); assertTrue(ack.bool("hit"))
        assertEquals(76, s.p(0).hp); assertEquals(29, s.p(1).ammo[0]); assertEquals(29, ack.int("a0"))
        val hit = s.ofType(Proto.HIT).single().msg
        assertEquals(24, hit.int("dmg")); assertEquals(76, hit.int("hp"))
    }

    @Test fun duplicateAndOutOfOrderEventsAreIgnored() {
        val s = Sim(); s.start()
        s.fire(1, 0, 30.0, seqOverride = 5)
        s.advance(300)
        val dup = s.fire(1, 0, 30.0, seqOverride = 5)
        val old = s.fire(1, 0, 30.0, seqOverride = 3)
        assertFalse(dup.bool("ok")); assertEquals("duplicate_or_old", dup.str("why"))
        assertFalse(old.bool("ok"))
        assertEquals(70, s.p(0).hp); assertEquals(29, s.p(1).ammo[0])
    }

    @Test fun staleEventsAreRejectedByAgeCheck() {
        val s = Sim(); s.start()
        s.fire(1, -1, 0.0)
        s.advance(300)
        val ack = s.fire(1, 0, 30.0, ts = s.now - 4000)
        assertEquals("stale", ack.str("why")); assertEquals(100, s.p(0).hp)
    }

    @Test fun cooldownRangeFriendlyFireConfidenceAndProtectionRules() {
        val s = Sim(); s.start()
        s.fire(1, 0, 30.0)
        assertEquals("cooldown", s.fire(1, 0, 30.0).str("why"))
        s.advance(300)
        s.advance(300); val r = s.fire(1, 0, 90.0); assertTrue(r.bool("ok")); assertEquals("out_of_range", r.str("why")); assertFalse(r.bool("hit"))
        s.advance(300); val lc = s.fire(1, 0, 30.0, conf = 1); assertEquals("low_confidence", lc.str("why"))
        s.advance(300); val ff = s.fire(0, 2, 30.0); assertEquals("friendly", ff.str("why")); assertEquals(100, s.p(2).hp)
        s.advance(300); val self = s.fire(1, 1, 5.0); assertEquals("bad_target", self.str("why"))
    }

    @Test fun eliminationHappensOnceScoresAndRespawns() {
        val s = Sim(); s.start()
        s.lobby(1, "weapon" to "shotgun") // ignored after start
        s.advance(1000)
        for (i in 0 until 6) { s.fire(1, 0, 2.0); s.advance(1000) }
        assertEquals(1, s.ofType(Proto.ELIM).size)
        assertFalse(s.p(0).alive); assertEquals(1, s.p(0).deaths); assertEquals(1, s.p(1).kills)
        val before = s.ofType(Proto.HIT).size
        val again = s.fire(1, 0, 2.0)
        assertEquals("target_dead", again.str("why")); assertEquals(before, s.ofType(Proto.HIT).size)
        s.advance(6000)
        assertTrue(s.p(0).alive); assertEquals(100, s.p(0).hp); assertEquals(30, s.p(0).ammo[0])
        assertEquals(1, s.p(1).kills)
    }

    @Test fun hostCanBeEliminatedLikeAnyoneAndShieldAbsorbsFirst() {
        val s = Sim(); s.start()
        s.p(0).shield = 30
        s.fire(1, 0, 10.0)
        assertEquals(100, s.p(0).hp); assertEquals(0, s.p(0).shield) // 30 dmg absorbed by shield
    }

    @Test fun scoreLimitEndsMatchAndFurtherEventsAreRejected() {
        val s = Sim(MatchSettings(mode = MatchMode.FFA, scoreLimit = 2, respawnSec = 2), 3)
        s.lobby(1, "weapon" to "sniper"); s.start()
        for (k in 0 until 2) {
            s.fire(1, 0, 50.0); s.advance(400)
            assertFalse("sniper one-shot kill", s.p(0).alive)
            s.advance(6000)
        }
        assertEquals(Phase.ENDED, s.e.phase); assertEquals("score_limit", s.e.endReason)
        assertEquals("not_running", s.fire(1, 2, 20.0).str("why"))
        assertTrue(s.ofType(Proto.END).isNotEmpty())
    }

    @Test fun matchEndsOnTimeAndLastStandingWhenNoRespawn() {
        val t = Sim(MatchSettings(mode = MatchMode.FFA, durationSec = 30, respawnSec = 0, scoreLimit = 99), 3); t.start()
        t.advance(31_000)
        assertEquals("time", t.e.endReason)
        val l = Sim(MatchSettings(mode = MatchMode.FFA, durationSec = 300, respawnSec = 0, scoreLimit = 99), 2)
        l.lobby(1, "weapon" to "sniper"); l.start()
        l.fire(1, 0, 20.0)
        assertEquals(Phase.ENDED, l.e.phase); assertEquals("last_standing", l.e.endReason)
    }

    @Test fun reloadAndSwitchFollowAuthoritativeRules() {
        val s = Sim(); s.start()
        for (i in 0 until 3) { s.fire(1, -1, 0.0); s.advance(300) }
        assertEquals(27, s.p(1).ammo[0])
        val r = s.send(1, Proto.RELOAD).first { it.msg.type == Proto.ACK }.msg
        assertTrue(r.bool("ok")); assertTrue(r.long("rl") > 0)
        assertEquals("reloading", s.fire(1, -1, 0.0).str("why"))
        s.advance(2300); assertEquals(30, s.p(1).ammo[0])
        s.send(1, Proto.SWITCH, "slot" to 1)
        assertEquals(1, s.p(1).activeSlot)
        s.advance(800)
        val a = s.fire(1, -1, 0.0, slot = 1); assertTrue(a.bool("ok")); assertEquals(11, s.p(1).ammo[1])
        assertEquals("slot_mismatch", s.fire(1, -1, 0.0, slot = 0).str("why"))
    }

    @Test fun emptyMagazineAutoReloads() {
        val s = Sim(); s.lobby(1, "weapon" to "sniper"); s.start()
        for (i in 0 until 5) { s.fire(1, -1, 0.0); s.advance(1600) }
        assertEquals(0, s.p(1).ammo[0]); assertTrue(s.p(1).reloadUntil > 0)
        s.advance(3500); assertEquals(5, s.p(1).ammo[0])
    }

    @Test fun reconnectWithSameTokenReattachesSlotAndNewPlayersCannotJoinMidMatch() {
        val s = Sim(); s.start()
        s.e.disconnected(1, s.now)
        assertFalse(s.p(1).connected)
        val r = s.e.join("token-1-xxxxxxxx", "P1", s.now)
        assertTrue(r.ok); assertEquals(1, r.id); assertTrue(s.p(1).connected); assertEquals(1, s.p(1).reconnects)
        assertEquals("in_progress", s.e.join("brand-new-token", "X", s.now).reason)
    }

    @Test fun lobbyFullAndDuplicateNamesHandled() {
        val s = Sim(MatchSettings(maxPlayers = 2), 2)
        assertEquals("full", s.e.join("another-token-1", "P0", s.now).reason)
        val t = Sim(n = 1); val r = t.e.join("zzzzzzzz-1234", "P0", t.now)
        assertEquals("P0 2", t.p(r.id).name)
    }

    @Test fun twentyFourPlayersFitInOneEngineAndSnapshotsStayUnderLineLimit() {
        val s = Sim(MatchSettings(mode = MatchMode.SQUAD, maxPlayers = 24, teamCount = 4), 24)
        assertEquals(24, s.e.players.size); assertEquals((0 until 24).toList(), s.ids)
        s.start()
        val snap = s.e.snapshot(5, s.now).encode()
        assertTrue("snapshot ${snap.length} bytes", snap.length < Proto.MAX_LINE)
        assertNotNull(Message.decode(snap))
    }

    @Test fun mirrorIgnoresOlderSnapshots() {
        val s = Sim(); s.start()
        val m = ClientMirror { s.now }; m.myId = 0
        val first = s.e.snapshot(0, s.now); s.e.snapshots(s.now)
        val second = s.e.snapshot(0, s.now)
        m.apply(second); val v2 = m.view
        m.apply(first)
        assertSame(v2, m.view)
    }

    @Test fun clientPredictionIsOverriddenByAuthoritativeAck() {
        val s = Sim(); s.start()
        val m = ClientMirror { s.now }; m.myId = 1
        m.apply(s.e.snapshot(1, s.now))
        val w = WeaponCatalog.get("rifle")
        assertTrue(m.weapon.canFire(s.now)); m.weapon.onFire(s.now, w); assertEquals(29, m.weapon.ammo[0])
        m.apply(Message.of(Proto.ACK, "k" to Proto.FIRE, "a0" to 12, "a1" to 12, "slot" to 0, "rl" to 0L, "ok" to true))
        assertEquals(12, m.weapon.ammo[0])
    }
}

class RematchTest {
    @Test fun rematchReturnsToLobbyAndResetsStats() {
        val e = HostEngine(MatchSettings(mode = MatchMode.FFA, scoreLimit = 99, durationSec = 30, respawnSec = 0), "ABCD")
        e.join("token-0-xxxxxxxx", "A", 0); e.join("token-1-xxxxxxxx", "B", 0)
        e.startMatch(0, false); e.tick(31_000)
        assertEquals(Phase.ENDED, e.phase)
        e.rematch(32_000)
        assertEquals(Phase.LOBBY, e.phase); assertTrue(e.players[0]!!.ready); assertFalse(e.players[1]!!.ready)
        assertNull(e.startMatch(33_000, false).error)
    }
}
