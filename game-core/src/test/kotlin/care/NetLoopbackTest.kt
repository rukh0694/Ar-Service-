package care

import care.core.*
import care.net.*
import org.junit.Assert.*
import org.junit.Test

class NetLoopbackTest {
    private fun waitFor(ms: Long = 6000, cond: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(25) }; return cond() }

    @Test fun hostAndTwoClientsConvergeOverRealSockets() {
        val host = HostNode(MatchSettings(mode = MatchMode.FFA, scoreLimit = 50, respawnSec = 3), "Host", "host-token-0001", "QWER", port = 0)
        val port = host.start()
        val c1 = ClientNode("127.0.0.1", port, "qwer", "One", "client-token-01"); c1.start()
        val c2 = ClientNode("127.0.0.1", port, "QWER", "Two", "client-token-02"); c2.start()
        try {
            assertTrue(waitFor { c1.status == LinkStatus.JOINED && c2.status == LinkStatus.JOINED })
            assertEquals(setOf(0, 1, 2), setOf(host.myId, c1.myId, c2.myId))
            c1.lobby("ready" to true, "weapon" to "sniper"); c2.lobby("ready" to true)
            assertTrue(waitFor { host.engine.players.values.all { it.ready } })
            assertNull(host.startMatch())
            assertTrue(waitFor { c1.mirror.view?.phase == Phase.RUNNING && c2.mirror.view?.phase == Phase.RUNNING })
            Thread.sleep(3300) // spawn protection
            c1.fire(0, host.myId, 40.0, Confidence.HIGH)
            assertTrue(waitFor { host.mirror.view?.player(host.myId)?.alive == false })   // sniper one-shot
            assertTrue(waitFor { listOf(c1, c2).all { it.mirror.view?.player(host.myId)?.alive == false } })
            for (n in listOf(host.mirror, c1.mirror, c2.mirror)) assertEquals(1, n.view!!.player(c1.myId)!!.kills)
            assertTrue(waitFor { c1.mirror.eventLog().any { it.kind == "ELIM" } && c2.mirror.eventLog().any { it.kind == "ELIM" } })
            // duplicate event over the wire is ignored
            val dup = Message.of(Proto.FIRE, "seq" to 1, "ts" to c2.ts(), "slot" to 0, "target" to c1.myId, "d10" to 300, "conf" to 3)
            c2.send(dup); c2.send(dup)
            Thread.sleep(500)
            assertTrue(host.engine.players[c1.myId]!!.hp >= 70)
            assertTrue(c1.rttMs in 0.0..500.0 || waitFor { c1.rttMs >= 0 })
            // host leaves: clients end safely
            host.leave()
            assertTrue(waitFor { c1.mirror.ended && c2.mirror.ended })
        } finally { c1.leave(); c2.leave(); host.leave() }
    }

    @Test fun wrongMatchCodeIsRejected() {
        val host = HostNode(MatchSettings(), "Host", "host-token-0002", "ABCD", port = 0); val port = host.start()
        val c = ClientNode("127.0.0.1", port, "ZZZZ", "X", "client-token-xx"); c.start()
        try { assertTrue(waitFor { c.status == LinkStatus.REJECTED }); assertEquals("wrong_code", c.statusReason) } finally { c.leave(); host.leave() }
    }

    @Test fun clientDisconnectInLobbyFreesTheSlot() {
        val host = HostNode(MatchSettings(), "Host", "host-token-0003", "ABCD", port = 0); val port = host.start()
        val c = ClientNode("127.0.0.1", port, "ABCD", "X", "client-token-yy"); c.start()
        try {
            assertTrue(waitFor { host.playerCount() == 2 }); c.leave()
            assertTrue(waitFor { host.playerCount() == 1 })
        } finally { host.leave() }
    }

    @Test fun garbageInputNeverCrashesTheHost() {
        val host = HostNode(MatchSettings(), "Host", "host-token-0004", "ABCD", port = 0); val port = host.start()
        try {
            java.net.Socket("127.0.0.1", port).use { s ->
                s.getOutputStream().write("not a message\n\u0000\u0001%%%\nJOIN|ver=9\n".toByteArray()); s.getOutputStream().flush(); Thread.sleep(300)
            }
            java.net.Socket("127.0.0.1", port).use { s -> s.getOutputStream().write(ByteArray(40000) { 'a'.code.toByte() }); s.getOutputStream().flush(); Thread.sleep(300) }
            val c = ClientNode("127.0.0.1", port, "ABCD", "Ok", "client-token-zz"); c.start()
            assertTrue(waitFor { c.status == LinkStatus.JOINED }); c.leave()
        } finally { host.leave() }
    }

    @Test fun discoveryAnnouncementReachesListener() {
        val port = 47999
        val found = java.util.concurrent.atomic.AtomicReference<FoundMatch?>()
        val l = Discovery.Listener(port) { found.set(it) }; l.start(); Thread.sleep(200)
        val a = Discovery.Announcer({ Discovery.encode("QWER", 47821, "Host|1", 3, 24) }, { listOf(java.net.InetAddress.getByName("127.0.0.1")) }, port); a.start()
        try {
            assertTrue(waitFor(4000) { found.get() != null })
            val f = found.get()!!
            assertEquals("QWER", f.code); assertEquals(47821, f.tcpPort); assertEquals("Host|1", f.name); assertEquals(3, f.players)
        } finally { a.stop(); l.stop() }
        assertNull(Discovery.decode("garbage", "1.2.3.4", 0)); assertNull(Discovery.decode("CARE1|X|99999|n|1|2", "1.2.3.4", 0))
    }

    @Test fun broadcastAddressMath() {
        val a = java.net.InetAddress.getByName("192.168.43.17") as java.net.Inet4Address
        assertEquals("192.168.43.255", NetUtil.computeBroadcast(a, 24)!!.hostAddress)
        assertEquals("192.168.47.255", NetUtil.computeBroadcast(a, 20)!!.hostAddress)
    }
}
