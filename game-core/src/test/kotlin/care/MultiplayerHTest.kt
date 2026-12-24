package care

import care.core.*
import org.junit.Assert.*
import org.junit.Test

/** Milestone H simulation tests. These simulate players in the host state machine;
 *  they do NOT prove 24 real phones work — that needs physical testing. */
class MultiplayerHTest {
    @Test fun capacity24SimulatedPlayersAndSnapshotSize() {
        val e = HostEngine(MatchSettings(mode = MatchMode.SQUAD, maxPlayers = 24, scoreLimit = 50), "ABCD")
        var now = 100_000L
        for (i in 0 until 24) {
            val r = e.join("token-$i-xxxxxxxxxxxx", "Player$i", now)
            assertTrue("join $i", r.ok)
        }
        assertFalse(e.join("token-24-xxxxxxxxxxx", "Extra", now).ok) // full
        assertEquals(12, e.players.values.count { it.team == 1 })
        assertEquals(12, e.players.values.count { it.team == 2 })
        assertNull(e.startMatch(now, false).error)
        now += 4000; e.tick(now)
        val snap = e.snapshot(0, now).encode()
        println("24-player snapshot bytes: ${snap.toByteArray().size}")
        assertTrue(snap.toByteArray().size < 4096)
        // every simulated player fires once at an opponent; host validates all
        var hits = 0
        for (p in e.players.values.toList()) {
            val opponents = e.players.values.filter { it.team != p.team }
            val target = opponents[p.id % opponents.size]
            val out = e.handle(p.id, Message.of(Proto.FIRE, "seq" to 1L, "ts" to now, "slot" to 0,
                "target" to target.id, "d10" to 100, "conf" to 3), now)
            if (out.any { it.msg.type == Proto.ACK && it.msg.bool("hit") }) hits++
        }
        assertEquals(24, hits)
    }

    @Test fun hostPlayerGetsNoAdvantage() {
        val e = HostEngine(MatchSettings(mode = MatchMode.SQUAD, scoreLimit = 5), "ABCD")
        var now = 100_000L
        e.join("host-token-xxxxxxxxx", "Host", now)
        e.join("guest-token-xxxxxxxx", "Guest", now)
        e.startMatch(now, false); now += 4000; e.tick(now)
        // host sprinting: fire rejected exactly like a client
        e.handle(0, Message.of(Proto.SPRINT, "seq" to 1L, "ts" to now, "on" to true), now)
        val ack = e.handle(0, Message.of(Proto.FIRE, "seq" to 2L, "ts" to now, "slot" to 0,
            "target" to 1, "d10" to 100, "conf" to 3), now)
            .first { it.msg.type == Proto.ACK }.msg
        assertFalse(ack.bool("ok")); assertEquals("sprinting", ack.str("why"))
        // host can be eliminated by guest
        e.handle(0, Message.of(Proto.SPRINT, "seq" to 3L, "ts" to now, "on" to false), now)
        e.players[0]!!.hp = 10
        e.handle(1, Message.of(Proto.FIRE, "seq" to 1L, "ts" to now, "slot" to 0,
            "target" to 0, "d10" to 100, "conf" to 3), now)
        assertFalse(e.players[0]!!.alive)
        assertEquals(1, e.players[1]!!.kills)
    }

    @Test fun disconnectReconnectPreservesSlotAndState() {
        val e = HostEngine(MatchSettings(mode = MatchMode.SQUAD, scoreLimit = 5), "ABCD")
        var now = 100_000L
        e.join("host-token-xxxxxxxxx", "Host", now)
        val guest = e.join("guest-token-xxxxxxxx", "Guest", now).id
        e.startMatch(now, false); now += 4000; e.tick(now)
        e.players[guest]!!.hp = 55
        e.players[guest]!!.grenades = 1
        e.disconnected(guest, now)
        assertFalse(e.players[guest]!!.connected)
        // disconnected player cannot be hit
        val ack = e.handle(0, Message.of(Proto.FIRE, "seq" to 1L, "ts" to now, "slot" to 0,
            "target" to guest, "d10" to 100, "conf" to 3), now)
            .first { it.msg.type == Proto.ACK }.msg
        assertEquals("target_disconnected", ack.str("why"))
        // reconnect with same token restores same slot/state even mid-match
        now += 10_000
        val r = e.join("guest-token-xxxxxxxx", "Guest", now)
        assertTrue(r.ok); assertEquals(guest, r.id)
        assertEquals(55, e.players[guest]!!.hp)
        assertEquals(1, e.players[guest]!!.grenades)
        assertEquals(1, e.players[guest]!!.reconnects)
    }

    @Test fun eventFloodIsRateLimited() {
        val e = HostEngine(MatchSettings(mode = MatchMode.FFA, scoreLimit = 50), "ABCD")
        var now = 100_000L
        e.join("host-token-xxxxxxxxx", "Host", now)
        e.join("guest-token-xxxxxxxx", "Guest", now)
        e.startMatch(now, false); now += 4000; e.tick(now)
        var limited = 0
        for (i in 1..60) {
            val ack = e.handle(1, Message.of(Proto.SPRINT, "seq" to i.toLong(), "ts" to now, "on" to (i % 2 == 0)), now)
                .first { it.msg.type == Proto.ACK }.msg
            if (ack.str("why") == "rate_limited") limited++
        }
        assertTrue(limited > 0)
    }
}
