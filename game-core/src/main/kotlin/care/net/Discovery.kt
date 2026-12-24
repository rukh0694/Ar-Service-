package care.net

import care.core.Message
import care.core.Proto
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

class FoundMatch(val code: String, val host: String, val tcpPort: Int, val name: String, val players: Int, val max: Int, val seenMs: Long)

/**
 * LAN discovery over UDP broadcast. This only advertises "a match with code X is at ip:port";
 * it does not carry gameplay and needs no internet. Works on a shared Wi-Fi or a phone hotspot.
 */
object Discovery {
    fun encode(code: String, tcpPort: Int, name: String, players: Int, max: Int) =
        "CARE${Proto.VERSION}|${Message.escape(code)}|$tcpPort|${Message.escape(name)}|$players|$max"

    fun decode(text: String, fromHost: String, now: Long): FoundMatch? {
        val p = text.trim().split('|')
        if (p.size < 6 || p[0] != "CARE${Proto.VERSION}") return null
        val code = Message.unescape(p[1]) ?: return null
        val port = p[2].toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return FoundMatch(code, fromHost, port, Message.unescape(p[3]) ?: "", p[4].toIntOrNull() ?: 0, p[5].toIntOrNull() ?: 0, now)
    }

    class Announcer(
        private val info: () -> String,
        private val targets: () -> List<InetAddress>,
        private val port: Int = Proto.DISCOVERY_PORT
    ) {
        @Volatile private var running = false
        fun start() {
            running = true
            Thread({
                var sock: DatagramSocket? = null
                try {
                    sock = DatagramSocket()
                    sock.broadcast = true
                    while (running) {
                        val data = info().toByteArray(Charsets.UTF_8)
                        for (t in targets()) {
                            try { sock.send(DatagramPacket(data, data.size, t, port)) } catch (_: Exception) {}
                        }
                        Thread.sleep(1000)
                    }
                } catch (_: Exception) {
                } finally { sock?.close() }
            }, "care-announce").apply { isDaemon = true }.start()
        }
        fun stop() { running = false }
    }

    class Listener(private val port: Int = Proto.DISCOVERY_PORT, private val onFound: (FoundMatch) -> Unit) {
        @Volatile private var running = false
        @Volatile private var sock: DatagramSocket? = null
        var bindError: String? = null
            private set

        fun start() {
            running = true
            Thread({
                try {
                    val s = DatagramSocket(null)
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(port))
                    s.soTimeout = 1000
                    sock = s
                    val buf = ByteArray(1024)
                    while (running) {
                        try {
                            val pkt = DatagramPacket(buf, buf.size)
                            s.receive(pkt)
                            val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                            decode(text, pkt.address.hostAddress ?: continue, System.currentTimeMillis())?.let(onFound)
                        } catch (_: SocketTimeoutException) {}
                    }
                    s.close()
                } catch (e: Exception) { bindError = e.message }
            }, "care-discover").apply { isDaemon = true }.start()
        }
        fun stop() { running = false; sock?.close() }
    }
}

object NetUtil {
    /** Directed broadcast addresses of every up, non-loopback IPv4 interface (Wi-Fi, hotspot/tether), plus the limited broadcast. */
    fun broadcastTargets(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces().toList()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a !is Inet4Address) continue
                    ia.broadcast?.let { out.add(it) } ?: computeBroadcast(a, ia.networkPrefixLength.toInt())?.let { out.add(it) }
                }
            }
        } catch (_: Exception) {}
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        return out.toList()
    }

    fun computeBroadcast(addr: Inet4Address, prefix: Int): InetAddress? {
        if (prefix !in 1..30) return null
        val b = addr.address
        val mask = (-1 shl (32 - prefix))
        val ip = ((b[0].toInt() and 255) shl 24) or ((b[1].toInt() and 255) shl 16) or ((b[2].toInt() and 255) shl 8) or (b[3].toInt() and 255)
        val bc = ip or mask.inv()
        return InetAddress.getByAddress(byteArrayOf((bc ushr 24).toByte(), (bc ushr 16).toByte(), (bc ushr 8).toByte(), bc.toByte()))
    }

    /** Local IPv4 addresses (for display, so a friend can type the host IP manually if discovery is blocked). */
    fun localIPv4(): List<String> {
        val out = ArrayList<String>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces().toList()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) { val a = ia.address; if (a is Inet4Address) out.add(a.hostAddress ?: continue) }
            }
        } catch (_: Exception) {}
        return out
    }
}
