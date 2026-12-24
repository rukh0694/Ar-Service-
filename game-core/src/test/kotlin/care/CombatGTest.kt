package care

import care.core.*
import org.junit.Assert.*
import org.junit.Test

class CombatGTest {
    private class Sim {
        var now = 100_000L
        val e = HostEngine(MatchSettings(mode = MatchMode.SQUAD, scoreLimit = 5, respawnSec = 5), "ABCD")
        val seq = IntArray(24)
        val out = ArrayList<Outbound>()
        init { for (i in 0 until 3) e.join("token-$i-xxxxxxxx", "P$i", now) }
        fun start() { out.addAll(e.startMatch(now, false).out); now += 4000; out.addAll(e.tick(now)) }
        fun advance(ms: Long) { var left = ms; while (left > 0) { val st = minOf(250L, left); now += st; left -= st; out.addAll(e.tick(now)) } }
        fun send(from: Int, type: String, vararg kv: Pair<String, Any>): Message {
            val o = e.handle(from, Message.of(type, "seq" to (++seq[from]).toLong(), "ts" to now, *kv), now)
            out.addAll(o)
            return o.first { it.to == from && it.msg.type == Proto.ACK }.msg
        }
        fun p(id: Int) = e.players[id]!!
    }

    @Test fun startingCountsAndGrenadeFuseDamage() {
        val s = Sim(); s.start()
        assertEquals(2, s.p(1).grenades); assertEquals(3, s.p(1).medical)
        // player 1 (Blue? teams 1,2,1) targets player 2? ids 0,1,2 teams 1,2,1: 1 is Red, 0 Blue
        val ack = s.send(1, Proto.GRENADE, "target" to 0, "d10" to 100, "conf" to 3)
        assertTrue(ack.bool("ok")); assertEquals(1, s.p(1).grenades)
        assertEquals(100, s.p(0).hp) // fuse has not elapsed
        s.advance(PlayerRules.GRENADE_FUSE_MS + 300)
        assertEquals(100 - PlayerRules.GRENADE_DAMAGE, s.p(0).hp)
        assertTrue(s.out.any { it.msg.type == Proto.BOOM })
        // cooldown blocks immediate second throw
        val ack2 = s.send(1, Proto.GRENADE, "target" to 0, "d10" to 100, "conf" to 3)
        assertFalse(ack2.bool("ok"))
    }

    @Test fun grenadeValidation() {
        val s = Sim(); s.start()
        assertEquals("friendly", s.send(0, Proto.GRENADE, "target" to 2, "d10" to 100, "conf" to 3).str("why"))
        assertEquals("low_confidence", s.send(1, Proto.GRENADE, "target" to 0, "d10" to 100, "conf" to 1).str("why"))
        assertEquals("out_of_range", s.send(1, Proto.GRENADE, "target" to 0, "d10" to 400, "conf" to 3).str("why"))
        assertEquals(2, s.p(1).grenades) // rejected throws consume nothing
    }

    @Test fun medicalChannelHealsAndFireInterrupts() {
        val s = Sim(); s.start()
        s.p(0).hp = 40
        val ack = s.send(0, Proto.MEDICAL)
        assertTrue(ack.bool("ok")); assertEquals(2, s.p(0).medical)
        s.advance(PlayerRules.MEDICAL_CHANNEL_MS + 300)
        assertEquals(90, s.p(0).hp)
        assertTrue(s.out.any { it.msg.type == Proto.HEAL })
        // interrupt: start healing, then fire
        s.p(0).hp = 40
        s.send(0, Proto.MEDICAL)
        s.send(0, Proto.FIRE, "slot" to 0, "target" to -1, "d10" to 0, "conf" to 3)
        s.advance(PlayerRules.MEDICAL_CHANNEL_MS + 300)
        assertEquals(40, s.p(0).hp)
        // full hp refused
        s.p(0).hp = 100
        assertEquals("full_hp", s.send(0, Proto.MEDICAL).str("why"))
    }

    @Test fun sprintBlocksFireAndDrainsStamina() {
        val s = Sim(); s.start()
        assertTrue(s.send(1, Proto.SPRINT, "on" to true).bool("ok"))
        val fire = s.send(1, Proto.FIRE, "slot" to 0, "target" to 0, "d10" to 100, "conf" to 3)
        assertFalse(fire.bool("ok")); assertEquals("sprinting", fire.str("why"))
        s.advance(2000)
        assertTrue(s.p(1).stamina < 70.0)
        s.send(1, Proto.SPRINT, "on" to false)
        val before = s.p(1).stamina
        s.advance(2000)
        assertTrue(s.p(1).stamina > before)
        // snapshot carries G state
        val snap = s.e.snapshot(1, s.now)
        assertTrue(snap.str("p1").split(',').size >= 14)
    }
}
