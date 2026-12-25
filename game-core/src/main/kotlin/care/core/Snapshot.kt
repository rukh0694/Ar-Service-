package care.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.max

class PlayerView(
    val id: Int, val name: String, val team: Int, val hp: Int, val shield: Int,
    val ammo0: Int, val ammo1: Int, val slot: Int, val kills: Int, val deaths: Int, val assists: Int,
    val alive: Boolean, val connected: Boolean, val ready: Boolean, val reloading: Boolean,
    val weapon: String,
    val visualConsent: Boolean = false,
    val grenades: Int = PlayerRules.START_GRENADES,
    val medical: Int = PlayerRules.START_MEDICAL,
    val stamina: Int = 100,
    val sprinting: Boolean = false,
    val healing: Boolean = false,
    val flashbangs: Int = PlayerRules.START_FLASH,
    val smokes: Int = PlayerRules.START_SMOKE,
    val selfEnrolled: Boolean = false,
    val selfProfileViews: Int = 0
)

class FeedEvent(val timeMs: Long, val kind: String, val text: String, val actor: Int = -1, val victim: Int = -1, val dmg: Int = 0)

class MatchView(
    val phase: Phase, val settings: MatchSettings, val code: String, val leftSec: Long, val recvMs: Long, val snapSeq: Long,
    val endReason: String, val players: List<PlayerView>, val teamScores: Map<Int, Int>,
    val respawnMs: Long, val protectedNow: Boolean
) {
    fun player(id: Int): PlayerView? = players.firstOrNull { it.id == id }
    fun timeLeftSec(nowMs: Long): Long = if (phase == Phase.RUNNING) max(0L, leftSec - (nowMs - recvMs) / 1000) else leftSec
    fun sameTeam(a: PlayerView, b: PlayerView) = settings.mode == MatchMode.SQUAD && a.team != 0 && a.team == b.team
}

/** Client-side prediction so the Fire button feels instant; the host's ACK/SNAP always overrides it. */
class LocalWeaponState {
    var ammo = intArrayOf(0, 0)
    var slot = 0
    var reloadUntil = 0L
    var nextFireAt = 0L

    fun sync(a0: Int, a1: Int, slotNow: Int, reloadLeftMs: Long, now: Long) {
        ammo[0] = a0; ammo[1] = a1; slot = slotNow
        reloadUntil = if (reloadLeftMs > 0) now + reloadLeftMs else 0L
    }

    fun canFire(now: Long): Boolean = ammo[slot] > 0 && now >= reloadUntil && now >= nextFireAt
    fun onFire(now: Long, w: WeaponDef) {
        ammo[slot] = max(0, ammo[slot] - 1)
        nextFireAt = now + w.fireIntervalMs
        if (ammo[slot] == 0) reloadUntil = now + w.reloadMs
    }
    fun onReload(now: Long, w: WeaponDef) { if (ammo[slot] < w.magazine && now >= reloadUntil) reloadUntil = now + w.reloadMs }
    fun tickReload(now: Long, w: WeaponDef) { if (reloadUntil in 1..now) { ammo[slot] = w.magazine; reloadUntil = 0L } }
}

/**
 * Applies host broadcasts to a local read-only copy of the match. Older snapshots never overwrite newer ones,
 * so duplicate / out-of-order delivery converges to the host's state.
 */
class ClientMirror(private val clock: () -> Long) {
    @Volatile var view: MatchView? = null
        private set
    @Volatile var myId = -1
    val weapon = LocalWeaponState()
    val feed = ConcurrentLinkedQueue<FeedEvent>()
    @Volatile var lastAckReason = ""
    @Volatile var lastAckHit = false
    @Volatile var ended = false
    @Volatile var snapshotsReceived = 0L
    @Volatile var rejectedByHost = 0L
    private var lastSeq = -1L
    /** Milestone S received self-enrollment packages, memory-only. App imports and purges these. */
    val profiles = ConcurrentHashMap<Int, String>()
    @Volatile var profileRevision = 0L
        private set
    private val log = ArrayList<FeedEvent>()

    /** Full event log for the results screen (host-confirmed events only). */
    fun eventLog(): List<FeedEvent> = synchronized(log) { ArrayList(log) }

    private fun push(e: FeedEvent) {
        feed.add(e)
        while (feed.size > 64) feed.poll()
        synchronized(log) { log.add(e); if (log.size > 400) log.removeAt(0) }
    }

    private fun nameOf(id: Int): String = view?.player(id)?.name ?: "P$id"

    fun apply(msg: Message) {
        val now = clock()
        when (msg.type) {
            Proto.SNAP -> applySnapshot(msg, now)
            Proto.HIT -> {
                val a = msg.int("a"); val v = msg.int("v"); val dmg = msg.int("dmg")
                push(FeedEvent(now, "HIT", "${nameOf(a)} hit ${nameOf(v)} (-$dmg)", a, v, dmg))
            }
            Proto.ELIM -> {
                val k = msg.int("k"); val v = msg.int("v")
                val tk = msg.bool("tk")
                push(FeedEvent(now, "ELIM", if (k == v) "${nameOf(v)} eliminated" else if (tk) "${nameOf(k)} eliminated teammate ${nameOf(v)}" else "${nameOf(k)} eliminated ${nameOf(v)}", k, v))
            }
            Proto.SPAWN -> push(FeedEvent(now, "SPAWN", "${nameOf(msg.int("p"))} respawned", msg.int("p")))
            Proto.START -> { ended = false; push(FeedEvent(now, "START", "Match started")) }
            Proto.END -> { ended = true; push(FeedEvent(now, "END", "Match ended: ${msg.str("reason")}")) }
            Proto.ACK -> {
                if (msg.str("k") == Proto.FIRE || msg.str("k") == Proto.RELOAD || msg.str("k") == Proto.SWITCH) {
                    weapon.sync(msg.int("a0"), msg.int("a1"), msg.int("slot"), msg.long("rl"), now)
                }
                lastAckHit = msg.bool("hit")
                lastAckReason = msg.str("why")
                if (!msg.bool("ok")) rejectedByHost++
            }
            Proto.INFO -> push(FeedEvent(now, "INFO", msg.str("text")))
            Proto.BOOM -> push(FeedEvent(now, "BOOM", "${nameOf(msg.int("a"))} grenade hit ${nameOf(msg.int("v"))} (-${msg.int("dmg")})", msg.int("a"), msg.int("v"), msg.int("dmg")))
            Proto.GEAR_FX -> push(FeedEvent(now, "GEARFX", "${nameOf(msg.int("a"))} threw ${msg.str("kind")}", msg.int("a"), msg.int("v"), 0))
            Proto.HEAL -> push(FeedEvent(now, "HEAL", "${nameOf(msg.int("p"))} healed +${msg.int("amt")}", msg.int("p")))
            Proto.PROFILE_SYNC -> {
                val pid = msg.int("p", -1)
                if (pid >= 0) {
                    if (msg.bool("del")) profiles.remove(pid) else msg.str("pkg").takeIf { it.isNotEmpty() }?.let { profiles[pid] = it }
                    profileRevision++
                }
            }
        }
    }

    private fun applySnapshot(m: Message, now: Long) {
        try {
            val seq = m.long("seq")
            if (seq <= lastSeq && m.str("phase") == view?.phase?.name) return // stale / duplicate
            lastSeq = seq
            val settings = MatchSettings.from(m)
            val n = m.int("n")
            val players = ArrayList<PlayerView>(n)
            for (i in 0 until n) {
                val p = m.str("p$i").split(',')
                if (p.size < 11) continue
                val flags = p[10].toInt()
                players.add(PlayerView(
                    p[0].toInt(), m.str("n$i"), p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5].toInt(), p[6].toInt(),
                    p[7].toInt(), p[8].toInt(), p[9].toInt(), flags and 1 != 0, flags and 2 != 0, flags and 4 != 0, flags and 8 != 0,
                    m.str("w$i"), flags and 16 != 0,
                    if (p.size > 11) p[11].toInt() else PlayerRules.START_GRENADES,
                    if (p.size > 12) p[12].toInt() else PlayerRules.START_MEDICAL,
                    if (p.size > 13) p[13].toInt() else 100,
                    flags and 32 != 0, flags and 64 != 0,
                    if (p.size > 14) p[14].toInt() else PlayerRules.START_FLASH,
                    if (p.size > 15) p[15].toInt() else PlayerRules.START_SMOKE,
                    flags and 128 != 0,
                    if (p.size > 16) p[16].toInt() else 0
                ))
            }
            val scores = HashMap<Int, Int>()
            for (t in m.str("ts").split(',')) { val kv = t.split(':'); if (kv.size == 2) scores[kv[0].toInt()] = kv[1].toInt() }
            val me = m.str("me").split(',')
            var resp = 0L; var prot = false
            if (me.size >= 2) { resp = me[0].toLong(); prot = me[1] == "1" }
            val v = MatchView(Phase.valueOf(m.str("phase")), settings, m.str("code"), m.long("left"), now, seq, m.str("why"), players, scores, resp, prot)
            view = v
            snapshotsReceived++
            if (v.phase == Phase.ENDED) ended = true
            val mine = v.player(myId)
            if (mine != null) {
                val ws = weapon
                // do not clobber an in-flight local reload with a snapshot that predates it by < 1 snapshot
                ws.sync(mine.ammo0, mine.ammo1, mine.slot, if (mine.reloading) max(ws.reloadUntil - now, 300L) else 0L, now)
            }
        } catch (_: Exception) {
            // malformed snapshot: ignore, keep previous state
        }
    }

    fun clear() { view = null; lastSeq = -1; ended = false; feed.clear(); profiles.clear(); profileRevision++; synchronized(log) { log.clear() } }
}
