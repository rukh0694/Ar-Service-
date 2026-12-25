package care.net

import care.core.*
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

enum class LinkStatus { CONNECTING, JOINED, RECONNECTING, REJECTED, HOST_LOST, CLOSED }

/** Reads '\n'-terminated lines with a hard length cap; partial data survives read timeouts. */
internal class LineReader(private val ins: InputStream) {
    private val buf = ByteArrayOutputStream(256)
    fun readLine(): String? {
        while (true) {
            val b = ins.read()
            if (b < 0) return null
            if (b == '\n'.code) {
                val s = buf.toString("UTF-8")
                buf.reset()
                return s
            }
            if (buf.size() >= Proto.MAX_LINE) { buf.reset(); throw IOException("line too long") }
            buf.write(b)
        }
    }
}

/** Common helpers shared by host-local and remote players so both use identical message construction. */
abstract class BaseLink {
    abstract val mirror: ClientMirror
    abstract val myId: Int
    abstract val isHost: Boolean
    abstract fun send(msg: Message)
    abstract fun leave()

    private val seqCounter = AtomicLong(0)
    fun nextSeq(): Long = seqCounter.incrementAndGet()
    fun ts(): Long = System.nanoTime() / 1_000_000

    fun fire(slot: Int, target: Int, distM: Double, conf: Confidence) = send(Message.of(Proto.FIRE,
        "seq" to nextSeq(), "ts" to ts(), "slot" to slot, "target" to target, "d10" to (distM * 10).roundToInt(), "conf" to conf.level))
    fun reload() = send(Message.of(Proto.RELOAD, "seq" to nextSeq(), "ts" to ts()))
    fun switchSlot(slot: Int) = send(Message.of(Proto.SWITCH, "seq" to nextSeq(), "ts" to ts(), "slot" to slot))
    fun grenade(target: Int, distM: Double, conf: Confidence) = send(Message.of(Proto.GRENADE,
        "seq" to nextSeq(), "ts" to ts(), "target" to target, "d10" to (distM * 10).roundToInt(), "conf" to conf.level))
    fun gear(kind: String) = send(Message.of(Proto.GEAR, "seq" to nextSeq(), "ts" to ts(), "kind" to kind))
    fun medical() = send(Message.of(Proto.MEDICAL, "seq" to nextSeq(), "ts" to ts()))
    fun sprint(on: Boolean) = send(Message.of(Proto.SPRINT, "seq" to nextSeq(), "ts" to ts(), "on" to on))
    fun lobby(vararg kv: Pair<String, Any>) = send(Message.of(Proto.LOBBY, *kv))
    fun sendSelfProfile(pkg: String) = send(Message.of(Proto.PROFILE, "pkg" to pkg))
    fun deleteSelfProfile() = send(Message.of(Proto.PROFILE_DELETE))
}

/** Threaded TCP server: one reader and one writer thread per connection, bounded outgoing queues. */
class HostServer(private val port: Int, private val listener: Listener) {
    interface Listener {
        fun onOpened(connId: Int)
        fun onLine(connId: Int, line: String)
        fun onClosed(connId: Int)
    }

    private class Conn(val id: Int, val sock: Socket) {
        val queue = LinkedBlockingQueue<String>(512)
        @Volatile var open = true
    }

    private val conns = ConcurrentHashMap<Int, Conn>()
    private val ids = java.util.concurrent.atomic.AtomicInteger(0)
    private var server: ServerSocket? = null
    @Volatile private var running = false
    var boundPort = 0
        private set

    private companion object { const val CLOSE = "\u0000CLOSE" }

    fun start(): Int {
        val ss = ServerSocket()
        ss.reuseAddress = true
        try { ss.bind(InetSocketAddress(port)) } catch (e: IOException) { ss.bind(InetSocketAddress(0)) }
        server = ss
        boundPort = ss.localPort
        running = true
        Thread({ acceptLoop(ss) }, "care-accept").apply { isDaemon = true }.start()
        return boundPort
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running) {
            val s = try { ss.accept() } catch (e: IOException) { break }
            try { s.tcpNoDelay = true; s.keepAlive = true } catch (_: Exception) {}
            val c = Conn(ids.incrementAndGet(), s)
            conns[c.id] = c
            Thread({ writeLoop(c) }, "care-w-${c.id}").apply { isDaemon = true }.start()
            Thread({ readLoop(c) }, "care-r-${c.id}").apply { isDaemon = true }.start()
            listener.onOpened(c.id)
        }
    }

    private fun readLoop(c: Conn) {
        try {
            val lr = LineReader(BufferedInputStream(c.sock.getInputStream(), 8192))
            while (c.open) {
                val line = lr.readLine() ?: break
                if (line.isNotEmpty()) listener.onLine(c.id, line)
            }
        } catch (_: Exception) {
        } finally { drop(c) }
    }

    private fun writeLoop(c: Conn) {
        try {
            val out = c.sock.getOutputStream()
            while (c.open) {
                val line = c.queue.take()
                if (line == CLOSE) break
                out.write((line + "\n").toByteArray(Charsets.UTF_8))
                if (c.queue.isEmpty()) out.flush()
            }
            out.flush()
        } catch (_: Exception) {
        } finally { drop(c) }
    }

    private fun drop(c: Conn) {
        if (!c.open) return
        c.open = false
        try { c.sock.close() } catch (_: Exception) {}
        if (conns.remove(c.id) != null) listener.onClosed(c.id)
    }

    /** Queue a line; a client whose queue overflows is too slow and is disconnected. */
    fun send(connId: Int, line: String) {
        val c = conns[connId] ?: return
        if (!c.queue.offer(line)) drop(c)
    }

    fun closeAfterFlush(connId: Int) { conns[connId]?.queue?.offer(CLOSE) }
    fun close(connId: Int) { conns[connId]?.let { drop(it) } }
    fun connectionIds(): Set<Int> = conns.keys.toSet()

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        conns.values.toList().forEach { drop(it) }
    }
}

/** Host side: owns the engine, the TCP server and the ticker. The host phone also plays as player [myId]. */
class HostNode(
    settings: MatchSettings, private val hostName: String, token: String, val code: String,
    private val port: Int = Proto.TCP_PORT,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : BaseLink(), HostServer.Listener {

    val engine = HostEngine(settings, code)
    override val mirror = ClientMirror(clock)
    override var myId = 0
        private set
    override val isHost = true
    private val lock = Any()
    private val connToPlayer = ConcurrentHashMap<Int, Int>()
    private val playerToConn = ConcurrentHashMap<Int, Int>()
    private val lastRx = ConcurrentHashMap<Int, Long>()
    private val server = HostServer(port, this)
    @Volatile private var running = false
    var boundPort = 0
        private set
    @Volatile var malformed = 0L
        private set
    private val token = token

    fun start(): Int {
        boundPort = server.start()
        val r = synchronized(lock) { engine.join(token, hostName, clock()) }
        myId = r.id
        mirror.myId = myId
        synchronized(lock) { engine.setHostReady(true) }
        running = true
        Thread({ tickLoop() }, "care-host-tick").apply { isDaemon = true }.start()
        return boundPort
    }

    private fun tickLoop() {
        while (running) {
            try {
                val now = clock()
                val out = synchronized(lock) { engine.tick(now) }
                deliver(out)
                for ((conn, t) in lastRx) if (now - t > PlayerRules.HOST_TIMEOUT_MS) server.close(conn)
                Thread.sleep(50)
            } catch (_: InterruptedException) { break } catch (_: Exception) { }
        }
    }

    private fun deliver(out: List<Outbound>) {
        if (out.isEmpty()) return
        var broadcastLine: String? = null
        for (ob in out) {
            if (ob.to == Proto.ALL) {
                val line = broadcastLine ?: ob.msg.encode()
                for (c in server.connectionIds()) if (connToPlayer.containsKey(c)) server.send(c, line)
                mirror.apply(ob.msg)
            } else if (ob.to == myId) {
                mirror.apply(ob.msg)
            } else {
                val c = playerToConn[ob.to] ?: continue
                server.send(c, ob.msg.encode())
                if (ob.msg.type == Proto.REJECT) server.closeAfterFlush(c)
            }
        }
    }

    override fun onOpened(connId: Int) { lastRx[connId] = clock() }

    override fun onLine(connId: Int, line: String) {
        val now = clock()
        lastRx[connId] = now
        val msg = Message.decode(line)
        if (msg == null) { malformed++; return }
        val pid = connToPlayer[connId]
        if (pid == null) {
            if (msg.type != Proto.JOIN) return
            handleJoin(connId, msg, now)
            return
        }
        val out = synchronized(lock) { engine.handle(pid, msg, now) }
        deliver(out)
    }

    private fun handleJoin(connId: Int, msg: Message, now: Long) {
        fun reject(reason: String) {
            server.send(connId, Message.of(Proto.REJECT, "reason" to reason).encode())
            server.closeAfterFlush(connId)
        }
        if (msg.int("ver") != Proto.VERSION) return reject("version_mismatch")
        if (!msg.str("code").equals(code, ignoreCase = true)) return reject("wrong_code")
        val tok = msg.str("token")
        if (tok.length < 8) return reject("bad_token")
        val r = synchronized(lock) { engine.join(tok, msg.str("name"), now) }
        if (!r.ok) return reject(r.reason)
        playerToConn.put(r.id, connId)?.let { old -> if (old != connId) { connToPlayer.remove(old); server.close(old) } }
        connToPlayer[connId] = r.id
        server.send(connId, Message.of(Proto.WELCOME, "id" to r.id, "ver" to Proto.VERSION, "hts" to now, *engine.settings.toFields()).encode())
        val snaps = synchronized(lock) { engine.snapshots(now) }
        deliver(snaps)
        deliver(synchronized(lock) { engine.profileMessagesFor(r.id) })
    }

    override fun onClosed(connId: Int) {
        lastRx.remove(connId)
        val pid = connToPlayer.remove(connId) ?: return
        if (playerToConn[pid] != connId) return // already re-attached on a newer connection
        playerToConn.remove(pid)
        val out = synchronized(lock) { engine.disconnected(pid, clock()) }
        deliver(out)
    }

    // --- host-only controls (always local; no remote client can call these)
    fun updateSettings(s: MatchSettings): String? {
        val before = synchronized(lock) { engine.players.keys.toList() }
        val err = synchronized(lock) { engine.updateSettings(s) }
        if (err == null && s.idMode != IdMode.VISUAL) {
            deliver(before.map { Outbound(Proto.ALL, Message.of(Proto.PROFILE_SYNC, "p" to it, "del" to true)) })
        }
        return err
    }
    fun assignTeam(id: Int, team: Int): String? = synchronized(lock) { engine.assignTeam(id, team) }
    fun kick(id: Int) { val out = synchronized(lock) { engine.kick(id, clock()) }; deliver(out) }
    fun startMatch(requireReady: Boolean = true): String? {
        val r = synchronized(lock) { engine.startMatch(clock(), requireReady) }
        deliver(r.out)
        return r.error
    }
    fun endMatchNow() {
        val out = ArrayList<Outbound>()
        synchronized(lock) { engine.endMatch("host_ended", clock(), out) }
        deliver(out)
    }
    fun rematch() { val out = synchronized(lock) { engine.rematch(clock()) }; deliver(out) }
    fun playerCount(): Int = synchronized(lock) { engine.players.values.count { it.connected } }

    override fun send(msg: Message) {
        val out = synchronized(lock) { engine.handle(myId, msg, clock()) }
        deliver(out)
    }

    override fun leave() {
        if (!running && boundPort == 0) return
        running = false
        // tell everybody the host is leaving so clients end safely instead of timing out
        val bye = Message.of(Proto.INFO, "text" to "Host left - match ended").encode()
        for (c in server.connectionIds()) server.send(c, bye)
        val out = ArrayList<Outbound>()
        synchronized(lock) { engine.endMatch("host_left", clock(), out) }
        deliver(out)
        Thread.sleep(150)
        server.stop()
    }
}

/** Remote player: connects to the host, auto-reconnects for up to 60 s, and measures latency. */
class ClientNode(
    private val host: String, private val port: Int, private val code: String, private val name: String, private val token: String,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : BaseLink() {
    override val mirror = ClientMirror(clock)
    override var myId = -1
        private set
    override val isHost = false
    @Volatile var status = LinkStatus.CONNECTING
        private set
    @Volatile var statusReason = ""
        private set
    @Volatile var rttMs = -1.0
        private set
    @Volatile var maxRttMs = 0.0
        private set
    @Volatile var drops = 0
        private set
    @Volatile var reconnects = 0
        private set
    @Volatile var lastRxMs = 0L
        private set
    private var rttSum = 0.0
    private var rttCount = 0L
    val avgRttMs: Double get() = if (rttCount == 0L) -1.0 else rttSum / rttCount

    private val sendQ = LinkedBlockingQueue<String>(512)
    @Volatile private var closed = false
    @Volatile private var sock: Socket? = null
    private var everJoined = false
    private var lostAt = 0L

    fun start() { Thread({ runLoop() }, "care-client").apply { isDaemon = true }.start() }

    private fun runLoop() {
        var attempts = 0
        while (!closed) {
            try { connectOnce() } catch (e: Exception) { if (statusReason.isEmpty()) statusReason = e.message ?: e.javaClass.simpleName }
            if (closed || status == LinkStatus.REJECTED) break
            if (everJoined) { if (lostAt == 0L) { lostAt = clock(); drops++ } }
            attempts++
            if (!everJoined && attempts >= 3) { status = LinkStatus.HOST_LOST; break }
            if (everJoined && clock() - lostAt > 60_000) { status = LinkStatus.HOST_LOST; break }
            if (mirror.ended) { status = LinkStatus.CLOSED; break }
            status = LinkStatus.RECONNECTING
            // Milestone H: bounded exponential backoff so many phones do not hammer the host at once
            val backoff = minOf(6000L, 750L shl minOf(attempts, 3))
            try { Thread.sleep(backoff) } catch (_: InterruptedException) { break }
        }
    }

    private fun connectOnce() {
        val s = Socket()
        sock = s
        s.connect(InetSocketAddress(host, port), 4000)
        s.tcpNoDelay = true
        s.soTimeout = 1000
        sendQ.clear()
        lastRxMs = clock()
        val out = s.getOutputStream()
        val writer = Thread({
            try {
                while (!closed && !s.isClosed) {
                    val line = sendQ.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    out.write((line + "\n").toByteArray(Charsets.UTF_8)); out.flush()
                }
            } catch (_: Exception) { try { s.close() } catch (_: Exception) {} }
        }, "care-client-w").apply { isDaemon = true }
        writer.start()
        sendQ.offer(Message.of(Proto.JOIN, "ver" to Proto.VERSION, "code" to code, "name" to name, "token" to token).encode())
        var lastPing = 0L
        val lr = LineReader(BufferedInputStream(s.getInputStream(), 8192))
        try {
            while (!closed) {
                val now = clock()
                if (status == LinkStatus.JOINED && now - lastPing >= 1000) {
                    lastPing = now
                    sendQ.offer(Message.of(Proto.PING, "ts" to ts()).encode())
                }
                if (now - lastRxMs > PlayerRules.HOST_TIMEOUT_MS) throw IOException("host timeout")
                val line = try { lr.readLine() } catch (e: SocketTimeoutException) { continue } ?: break
                lastRxMs = clock()
                val msg = Message.decode(line) ?: continue
                handle(msg)
                if (status == LinkStatus.REJECTED) return
            }
        } finally {
            try { s.close() } catch (_: Exception) {}
        }
    }

    private fun handle(msg: Message) {
        when (msg.type) {
            Proto.WELCOME -> {
                myId = msg.int("id", -1)
                mirror.myId = myId
                if (everJoined) reconnects++
                everJoined = true
                lostAt = 0L
                statusReason = ""
                status = LinkStatus.JOINED
            }
            Proto.REJECT -> { statusReason = msg.str("reason"); status = LinkStatus.REJECTED }
            Proto.PONG -> {
                val rtt = (ts() - msg.long("ts")).toDouble().coerceAtLeast(0.0)
                rttMs = if (rttMs < 0) rtt else rttMs * 0.7 + rtt * 0.3
                if (rtt > maxRttMs) maxRttMs = rtt
                rttSum += rtt; rttCount++
            }
            else -> mirror.apply(msg)
        }
    }

    override fun send(msg: Message) { sendQ.offer(msg.encode()) }

    override fun leave() {
        if (closed) return
        try { sendQ.offer(Message.of(Proto.LEAVE).encode()); Thread.sleep(120) } catch (_: Exception) {}
        closed = true
        status = LinkStatus.CLOSED
        try { sock?.close() } catch (_: Exception) {}
    }
}
