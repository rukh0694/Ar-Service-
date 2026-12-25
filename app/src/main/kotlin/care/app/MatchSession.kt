package care.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import care.core.MatchSettings
import care.net.BaseLink
import care.net.ClientNode
import care.net.Discovery
import care.net.FoundMatch
import care.net.HostNode
import care.net.NetUtil
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Android glue around the pure-Kotlin network stack: match code, LAN discovery, multicast lock,
 * and binding to the Wi-Fi network so Android does not route game traffic over mobile data
 * (a Wi-Fi/hotspot without internet would otherwise be skipped by some phones).
 */
class MatchSession(private val ctx: Context, private val prefs: Prefs, private val visual: VisualService? = null) {
    var host: HostNode? = null
        private set
    var client: ClientNode? = null
        private set
    val link: BaseLink? get() = host ?: client
    var code = ""
        private set
    var loadoutSent = false
    var matchStartedAtMs = 0L
    val found = ConcurrentHashMap<String, FoundMatch>()

    private var announcer: Discovery.Announcer? = null
    private var listener: Discovery.Listener? = null
    private var mcLock: WifiManager.MulticastLock? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null

    private fun newCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val r = SecureRandom()
        return (1..4).map { alphabet[r.nextInt(alphabet.length)] }.joinToString("")
    }

    private fun acquireNetwork() {
        try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            mcLock = wm.createMulticastLock("care-lan").also { it.setReferenceCounted(false); it.acquire() }
        } catch (e: Exception) { Diag.log("net", "multicast lock failed: ${e.message}") }
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { cm.bindProcessToNetwork(network); Diag.log("net", "bound to Wi-Fi network") }
                override fun onLost(network: Network) { cm.bindProcessToNetwork(null) }
            }
            cm.registerNetworkCallback(req, cb)
            netCb = cb
        } catch (e: Exception) { Diag.log("net", "network bind skipped: ${e.message}") }
    }

    private fun releaseNetwork() {
        try { mcLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        mcLock = null
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            netCb?.let { cm.unregisterNetworkCallback(it) }
            cm.bindProcessToNetwork(null)
        } catch (_: Exception) {}
        netCb = null
    }

    fun createMatch(settings: MatchSettings): String {
        shutdown()
        code = newCode()
        visual?.purge("new match"); visual?.matchCode = code
        acquireNetwork()
        val h = HostNode(settings, prefs.playerName, prefs.token, code)
        val port = h.start()
        host = h
        announcer = Discovery.Announcer(
            { Discovery.encode(code, port, prefs.playerName, h.playerCount(), h.engine.settings.maxPlayers) },
            { NetUtil.broadcastTargets() }
        ).also { it.start() }
        Diag.log("net", "hosting match $code on port $port, addresses ${NetUtil.localIPv4()}")
        sendLoadout()
        return code
    }

    fun join(ip: String, port: Int, matchCode: String) {
        shutdown()
        code = matchCode.uppercase()
        visual?.purge("joining match"); visual?.matchCode = code
        acquireNetwork()
        val c = ClientNode(ip, port, code, prefs.playerName, prefs.token)
        client = c
        c.start()
        Diag.log("net", "joining $code at $ip:$port")
    }

    fun sendLoadout() {
        val l = link ?: return
        l.lobby("weapon" to prefs.weapon, "name" to prefs.playerName)
        loadoutSent = true
    }

    fun beginDiscovery() {
        if (listener != null) return
        acquireNetworkIfNeeded()
        listener = Discovery.Listener { f -> found["${f.host}:${f.tcpPort}"] = f }.also { it.start() }
    }

    private fun acquireNetworkIfNeeded() { if (mcLock == null && netCb == null) acquireNetwork() }

    fun discoveryError(): String? = listener?.bindError

    fun stopDiscovery() { listener?.stop(); listener = null }

    /** Stop advertising once the match is running (nobody new may join mid-match). */
    fun stopAnnouncing() { announcer?.stop(); announcer = null }

    fun shutdown() {
        val hadSession = host != null || client != null
        announcer?.stop(); announcer = null
        stopDiscovery()
        try { host?.leave() } catch (_: Exception) {}
        try { client?.leave() } catch (_: Exception) {}
        host = null; client = null; found.clear(); loadoutSent = false
        releaseNetwork()
        if (hadSession) visual?.purge("left match")
    }
}
