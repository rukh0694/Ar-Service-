package care.core

import care.visual.SelfEnrollment

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class JoinResult(val ok: Boolean, val id: Int, val reason: String = "")
class StartResult(val error: String?, val out: List<Outbound>)

/**
 * Automatic match authority. It is a pure state machine (no threads, no sockets, no clock of its own):
 * every call receives `now` in host-local milliseconds, which makes it deterministic and unit-testable.
 * The host phone is just player [hostId]; its events go through exactly the same validation as everyone else's.
 * No human approval is ever requested.
 *
 * LIMIT (by design): the host never receives camera frames, so it cannot verify that a claimed hit really
 * happened physically. It applies bounded rules instead (see [handleFire]); this is not perfect anti-cheat.
 */
class HostEngine(initial: MatchSettings, val code: String, val hostId: Int = 0) {
    var settings: MatchSettings = initial
        private set
    var phase: Phase = Phase.LOBBY
        private set
    val players = LinkedHashMap<Int, PlayerState>()
    var matchStartMs = 0L
        private set
    var endAtMs = 0L
        private set
    var endReason = ""
        private set

    private var snapSeq = 0L
    private var lastTickMs = 0L
    private var lastSnapMs = 0L
    private var dirty = false
    private class PendingGrenade(val attacker: Int, val target: Int, val distM: Double, val explodeAt: Long)
    private val pendingGrenades = ArrayList<PendingGrenade>()
    /** Milestone S memory-only self-enrollment packages by player id. Never persisted. */
    private val selfProfiles = HashMap<Int, String>()
    private val lastProfileMs = HashMap<Int, Long>()

    private fun weapon(id: String) = WeaponCatalog.get(id)
    fun sameTeam(a: PlayerState, b: PlayerState) =
        settings.mode == MatchMode.SQUAD && a.team != 0 && a.team == b.team

    // ---------------------------------------------------------------- lobby

    fun join(token: String, rawName: String, now: Long): JoinResult {
        players.values.firstOrNull { it.token == token }?.let { p ->
            if (!p.connected) p.reconnects++
            p.connected = true
            p.disconnectedAt = 0
            p.lastRxMs = now
            dirty = true
            return JoinResult(true, p.id)
        }
        if (token.length < 12) return JoinResult(false, -1, "bad_token")
        if (phase != Phase.LOBBY) return JoinResult(false, -1, "in_progress")
        if (players.size >= settings.maxPlayers) return JoinResult(false, -1, "full")
        var id = 0
        while (players.containsKey(id)) id++
        val p = PlayerState(id, token)
        p.name = uniqueName(sanitize(rawName), id)
        p.team = autoTeam()
        p.lastRxMs = now
        players[id] = p
        dirty = true
        return JoinResult(true, id)
    }

    private fun sanitize(s: String): String {
        val t = s.filter { !it.isISOControl() }.trim().take(16)
        return if (t.isEmpty()) "Player" else t
    }

    private fun uniqueName(base: String, id: Int): String {
        var name = base
        var k = 2
        while (players.values.any { it.name.equals(name, true) && it.id != id }) { name = "$base $k"; k++ }
        return name
    }

    private fun autoTeam(): Int {
        if (settings.mode == MatchMode.FFA) return 0
        var best = 1
        var bestCount = Int.MAX_VALUE
        for (t in 1..settings.teamCount) {
            val c = players.values.count { it.team == t }
            if (c < bestCount) { best = t; bestCount = c }
        }
        return best
    }

    fun updateSettings(s: MatchSettings): String? {
        if (phase != Phase.LOBBY) return "not_lobby"
        settings = s
        if (s.idMode != IdMode.VISUAL) {
            for (p in players.values) { p.visualConsent = false; clearSelfProfile(p) }
            selfProfiles.clear()
        }
        for (p in players.values) {
            p.team = when {
                s.mode == MatchMode.FFA -> 0
                p.team == 0 || p.team > s.teamCount -> autoTeam()
                else -> p.team
            }
        }
        dirty = true
        return null
    }

    fun assignTeam(id: Int, team: Int): String? {
        if (phase != Phase.LOBBY) return "not_lobby"
        val p = players[id] ?: return "no_player"
        if (settings.mode == MatchMode.FFA) return "ffa"
        if (team !in 1..settings.teamCount) return "bad_team"
        p.team = team
        dirty = true
        return null
    }

    fun kick(id: Int, now: Long): List<Outbound> {
        val out = ArrayList<Outbound>()
        if (id == hostId) return out
        out.add(Outbound(id, Message.of(Proto.REJECT, "reason" to "kicked")))
        removeOrDisconnect(id, now, out)
        return out
    }

    /** After a finished match: back to the lobby with the same roster; everyone must press ready again. */
    fun rematch(now: Long): List<Outbound> {
        if (phase != Phase.ENDED) return emptyList()
        players.values.filter { !it.connected }.map { it.id }.forEach { players.remove(it) }
        phase = Phase.LOBBY
        endReason = ""
        for (p in players.values) {
            p.ready = p.id == hostId; p.kills = 0; p.deaths = 0; p.assists = 0; p.alive = true; p.hp = PlayerRules.MAX_HP
        }
        dirty = true
        return snapshots(now)
    }

    fun setHostReady(ready: Boolean) { players[hostId]?.ready = ready; dirty = true }

    fun startMatch(now: Long, requireReady: Boolean = true): StartResult {
        if (phase != Phase.LOBBY) return StartResult("not_lobby", emptyList())
        val live = players.values.filter { it.connected }
        if (live.size < 2) return StartResult("need_two_players", emptyList())
        if (settings.mode == MatchMode.SQUAD && live.map { it.team }.toSet().size < 2) return StartResult("need_two_teams", emptyList())
        if (requireReady && live.any { it.id != hostId && !it.ready }) return StartResult("not_all_ready", emptyList())
        if (settings.idMode == IdMode.VISUAL && live.any { !it.visualConsent }) return StartResult("need_visual_consent", emptyList())
        if (settings.idMode == IdMode.VISUAL && settings.selfEnrollRequired && live.any { !it.selfEnrolled }) return StartResult("need_self_enrollment", emptyList())
        // drop players that are not connected so nobody ghost-plays
        players.values.filter { !it.connected }.map { it.id }.forEach { players.remove(it) }
        for (p in players.values) {
            p.hp = PlayerRules.MAX_HP; p.shield = PlayerRules.START_SHIELD; p.alive = true
            p.kills = 0; p.deaths = 0; p.assists = 0; p.activeSlot = 0
            p.ammo[0] = weapon(p.primary).magazine; p.ammo[1] = weapon(WeaponCatalog.SIDEARM_ID).magazine
            p.reloadUntil = 0; p.nextFireAt = 0; p.respawnAt = 0; p.invulnUntil = now + PlayerRules.RESPAWN_INVULN_MS
            p.grenades = PlayerRules.START_GRENADES; p.medical = PlayerRules.START_MEDICAL; p.flashbangs = PlayerRules.START_FLASH; p.smokes = PlayerRules.START_SMOKE
            p.grenadeReadyAt = 0; p.healUntil = 0; p.sprinting = false; p.stamina = PlayerRules.STAMINA_MAX
            p.lastSeq = 0; p.clockOffsetMin = Long.MAX_VALUE; p.damagers.clear()
        }
        pendingGrenades.clear()
        phase = Phase.RUNNING
        matchStartMs = now
        endAtMs = now + settings.durationSec * 1000L
        endReason = ""
        lastTickMs = now
        val out = ArrayList<Outbound>()
        out.add(Outbound(Proto.ALL, Message.of(Proto.START, *settings.toFields())))
        out.addAll(snapshots(now))
        return StartResult(null, out)
    }

    // ---------------------------------------------------------------- inbound

    fun handle(from: Int, msg: Message, now: Long): List<Outbound> {
        val p = players[from] ?: return emptyList()
        p.lastRxMs = now
        return when (msg.type) {
            Proto.PING -> {
                if (msg.has("ts")) p.clockOffsetMin = min(p.clockOffsetMin, now - msg.long("ts"))
                listOf(Outbound(from, Message.of(Proto.PONG, "ts" to msg.long("ts"), "hts" to now)))
            }
            Proto.LOBBY -> handleLobby(p, msg)
            Proto.PROFILE -> handleProfile(p, msg, now)
            Proto.PROFILE_DELETE -> deleteSelfProfile(p, withdrawConsent = true)
            Proto.FIRE -> handleFire(p, msg, now)
            Proto.RELOAD -> handleReload(p, msg, now)
            Proto.SWITCH -> handleSwitch(p, msg, now)
            Proto.GRENADE -> handleGrenade(p, msg, now)
            Proto.GEAR -> handleGear(p, msg, now)
            Proto.MEDICAL -> handleMedical(p, msg, now)
            Proto.SPRINT -> handleSprint(p, msg, now)
            Proto.LEAVE -> { val o = ArrayList<Outbound>(); removeOrDisconnect(from, now, o); o }
            else -> emptyList()
        }
    }

    private fun handleLobby(p: PlayerState, msg: Message): List<Outbound> {
        val out = ArrayList<Outbound>()
        if (msg.has("vconsent")) {
            val want = msg.bool("vconsent")
            // consent can be given only in the lobby of a Visual ID match, but withdrawn at any time
            if (!want) out.addAll(deleteSelfProfile(p, withdrawConsent = true))
            else if (phase == Phase.LOBBY && settings.idMode == IdMode.VISUAL) { p.visualConsent = true; dirty = true }
        }
        if (phase != Phase.LOBBY) return out
        if (msg.has("ready")) p.ready = msg.bool("ready")
        if (msg.has("weapon")) {
            val w = msg.str("weapon")
            if (WeaponCatalog.all.any { it.id == w }) p.primary = w
        }
        if (msg.has("name")) p.name = uniqueName(sanitize(msg.str("name")), p.id)
        dirty = true
        return out
    }

    private fun clearSelfProfile(p: PlayerState) {
        p.selfEnrolled = false; p.selfProfileViews = 0; p.selfProfileChecksum = ""
    }

    private fun deleteSelfProfile(p: PlayerState, withdrawConsent: Boolean): List<Outbound> {
        val had = selfProfiles.remove(p.id) != null || p.selfEnrolled
        clearSelfProfile(p)
        if (withdrawConsent) p.visualConsent = false
        dirty = true
        return if (had || withdrawConsent) listOf(Outbound(Proto.ALL, Message.of(Proto.PROFILE_SYNC, "p" to p.id, "del" to true))) else emptyList()
    }

    /** Host validates and distributes a player's own numeric profile; sender id must match package id. */
    private fun handleProfile(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        fun reject(reason: String) = listOf(Outbound(p.id, Message.of(Proto.INFO, "text" to "Self-enrollment rejected: $reason")))
        if (settings.idMode != IdMode.VISUAL) return reject("not_visual_mode")
        if (now - (lastProfileMs[p.id] ?: 0L) < 1500L) return reject("too_fast")
        lastProfileMs[p.id] = now
        val pkg = msg.str("pkg")
        val profile = SelfEnrollment.decode(pkg) ?: return reject("invalid_profile")
        if (profile.playerId != p.id) return reject("player_mismatch")
        if (!profile.isUsable(now, code)) return reject("expired_or_no_consent")
        selfProfiles[p.id] = pkg
        p.visualConsent = true
        p.selfEnrolled = true
        p.selfProfileViews = profile.viewCount
        p.selfProfileChecksum = profile.checksum
        dirty = true
        return listOf(
            Outbound(Proto.ALL, Message.of(Proto.PROFILE_SYNC, "p" to p.id, "pkg" to pkg, "views" to profile.viewCount)),
            Outbound(p.id, Message.of(Proto.INFO, "text" to "Self-enrollment shared ✓ (${profile.viewCount} views)"))
        )
    }

    /** Profiles a newly joined/reconnected phone needs, sent only to that phone. */
    fun profileMessagesFor(playerId: Int): List<Outbound> =
        selfProfiles.entries.sortedBy { it.key }.map { (id, pkg) ->
            Outbound(playerId, Message.of(Proto.PROFILE_SYNC, "p" to id, "pkg" to pkg, "views" to (players[id]?.selfProfileViews ?: 0)))
        }

    fun selfProfileCount(): Int = selfProfiles.size

    /** Returns null if the event may proceed, otherwise a short reason. Also advances the per-player sequence. */
    private fun gate(p: PlayerState, msg: Message, now: Long, needAlive: Boolean = true): String? {
        if (phase != Phase.RUNNING) return "not_running"
        // Milestone H: per-player event flood limit (host player included, no advantage)
        if (now - p.eventWindowStart >= 1000) { p.eventWindowStart = now; p.eventWindowCount = 0 }
        if (++p.eventWindowCount > PlayerRules.MAX_EVENTS_PER_SEC) return "rate_limited"
        val seq = msg.long("seq", -1)
        if (seq <= p.lastSeq) return "duplicate_or_old"
        p.lastSeq = seq
        if (msg.has("ts")) {
            val off = now - msg.long("ts")
            p.clockOffsetMin = min(p.clockOffsetMin, off)
            if (off - p.clockOffsetMin > PlayerRules.MAX_EVENT_AGE_MS) return "stale"
        }
        if (needAlive && !p.alive) return "dead"
        return null
    }

    private fun ack(p: PlayerState, msg: Message, ok: Boolean, reason: String, now: Long, vararg extra: Pair<String, Any>): Outbound {
        if (!ok) p.rejectedEvents++
        val reloadLeft = if (p.reloadUntil > now) (p.reloadUntil - now) else 0L
        val base = arrayOf<Pair<String, Any>>(
            "seq" to msg.long("seq"), "k" to msg.type, "ok" to ok, "why" to reason,
            "a0" to p.ammo[0], "a1" to p.ammo[1], "slot" to p.activeSlot, "rl" to reloadLeft, "hp" to p.hp
        )
        return Outbound(p.id, Message.of(Proto.ACK, *(base + extra)))
    }

    private fun handleFire(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        val out = ArrayList<Outbound>()
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        val slot = msg.int("slot", p.activeSlot)
        if (slot != p.activeSlot) return listOf(ack(p, msg, false, "slot_mismatch", now))
        val w = weapon(p.weaponId(slot))
        if (p.sprinting) return listOf(ack(p, msg, false, "sprinting", now))
        if (now < p.reloadUntil) return listOf(ack(p, msg, false, "reloading", now))
        if (p.ammo[slot] <= 0) return listOf(ack(p, msg, false, "empty", now))
        if (now < p.nextFireAt - PlayerRules.FIRE_TOLERANCE_MS) return listOf(ack(p, msg, false, "cooldown", now))

        p.ammo[slot]--
        p.healUntil = 0 // firing interrupts medical channel
        p.nextFireAt = max(p.nextFireAt, now - PlayerRules.FIRE_TOLERANCE_MS) + w.fireIntervalMs
        if (p.ammo[slot] == 0) { p.reloadUntil = now + w.reloadMs; p.reloadSlot = slot }

        var hit = false
        var hitReason = ""
        val tid = msg.int("target", -1)
        if (tid >= 0) {
            val v = players[tid]
            val conf = msg.int("conf", 0)
            val dist = msg.dbl("d10", -10.0) / 10.0
            hitReason = when {
                v == null || tid == p.id -> "bad_target"
                !v.connected -> "target_disconnected"
                !v.alive -> "target_dead"
                now < v.invulnUntil -> "target_protected"
                sameTeam(p, v) && !settings.friendlyFire -> "friendly"
                settings.idMode == IdMode.VISUAL && !v.visualConsent -> "not_consented"
                conf < Confidence.MEDIUM.level -> "low_confidence"
                dist < 0.0 || dist > rangeCap(w) * 1.03 -> "out_of_range"
                else -> ""
            }
            if (hitReason.isEmpty() && v != null) {
                hit = true
                val dmg = w.damageAt(min(dist, w.maxRange))
                damagePlayer(v, p, dmg, now, w.id, dist, out)
            }
        }
        out.add(ack(p, msg, true, if (hit) "hit" else hitReason, now, "hit" to hit))
        dirty = true
        return out
    }

    /** Visual mode has no reliable distance, so hits are additionally capped at the match's visual range (a game rule, not a measurement). */
    private fun rangeCap(w: WeaponDef): Double =
        if (settings.idMode == IdMode.VISUAL) min(w.maxRange, settings.visualMaxRangeM.toDouble()) else w.maxRange

    private fun handleReload(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        val slot = p.activeSlot
        val w = weapon(p.weaponId(slot))
        if (p.sprinting) return listOf(ack(p, msg, false, "sprinting", now))
        if (now < p.reloadUntil) return listOf(ack(p, msg, false, "reloading", now))
        if (p.ammo[slot] >= w.magazine) return listOf(ack(p, msg, false, "full", now))
        p.reloadUntil = now + w.reloadMs
        p.reloadSlot = slot
        dirty = true
        return listOf(ack(p, msg, true, "", now))
    }

    private fun handleSwitch(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        val slot = msg.int("slot", 0)
        if (slot !in 0..1) return listOf(ack(p, msg, false, "bad_slot", now))
        if (slot != p.activeSlot) {
            p.activeSlot = slot
            p.reloadUntil = 0 // switching cancels an unfinished reload
            p.nextFireAt = max(p.nextFireAt, now + PlayerRules.SWITCH_COOLDOWN_MS)
        }
        dirty = true
        return listOf(ack(p, msg, true, "", now))
    }

    // ---------------------------------------------------------------- Milestone G combat

    private fun handleGrenade(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        if (p.sprinting) return listOf(ack(p, msg, false, "sprinting", now))
        if (p.grenades <= 0) return listOf(ack(p, msg, false, "no_grenades", now))
        if (now < p.grenadeReadyAt) return listOf(ack(p, msg, false, "cooldown", now))
        val tid = msg.int("target", -1)
        val v = players[tid]
        val conf = msg.int("conf", 0)
        val dist = msg.dbl("d10", -10.0) / 10.0
        val reason = when {
            v == null || tid == p.id -> "bad_target"
            !v.connected -> "target_disconnected"
            !v.alive -> "target_dead"
            sameTeam(p, v) && !settings.friendlyFire -> "friendly"
            settings.idMode == IdMode.VISUAL && !v.visualConsent -> "not_consented"
            conf < Confidence.MEDIUM.level -> "low_confidence"
            dist < 0.0 || dist > PlayerRules.GRENADE_MAX_RANGE_M -> "out_of_range"
            else -> ""
        }
        if (reason.isNotEmpty()) return listOf(ack(p, msg, false, reason, now))
        p.grenades--
        p.grenadeReadyAt = now + PlayerRules.GRENADE_COOLDOWN_MS
        p.healUntil = 0
        pendingGrenades.add(PendingGrenade(p.id, tid, dist, now + PlayerRules.GRENADE_FUSE_MS))
        dirty = true
        return listOf(ack(p, msg, true, "thrown", now, "gren" to p.grenades))
    }

    /** Milestone P flash/smoke: host validates count/cooldown; effect is broadcast to every phone. */
    private fun handleGear(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        if (p.sprinting) return listOf(ack(p, msg, false, "sprinting", now))
        val kind = msg.str("kind")
        if (kind != "flash" && kind != "smoke") return listOf(ack(p, msg, false, "bad_gear", now))
        if (now < p.grenadeReadyAt) return listOf(ack(p, msg, false, "cooldown", now))
        if (kind == "flash") { if (p.flashbangs <= 0) return listOf(ack(p, msg, false, "no_flash", now)); p.flashbangs-- }
        else { if (p.smokes <= 0) return listOf(ack(p, msg, false, "no_smoke", now)); p.smokes-- }
        p.grenadeReadyAt = now + PlayerRules.GRENADE_COOLDOWN_MS
        p.healUntil = 0; dirty = true
        val dur = if (kind == "flash") PlayerRules.FLASH_WHITEOUT_MS else PlayerRules.SMOKE_CLOUD_MS
        return listOf(
            ack(p, msg, true, "thrown", now, "flash" to p.flashbangs, "smoke" to p.smokes),
            Outbound(Proto.ALL, Message.of(Proto.GEAR_FX, "a" to p.id, "v" to -1, "kind" to kind, "dur" to dur))
        )
    }

    private fun handleMedical(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        if (p.sprinting) return listOf(ack(p, msg, false, "sprinting", now))
        if (p.medical <= 0) return listOf(ack(p, msg, false, "no_medical", now))
        if (p.hp >= PlayerRules.MAX_HP) return listOf(ack(p, msg, false, "full_hp", now))
        if (now < p.healUntil) return listOf(ack(p, msg, false, "healing", now))
        p.medical--
        p.healUntil = now + PlayerRules.MEDICAL_CHANNEL_MS
        dirty = true
        return listOf(ack(p, msg, true, "healing", now, "med" to p.medical))
    }

    private fun handleSprint(p: PlayerState, msg: Message, now: Long): List<Outbound> {
        gate(p, msg, now)?.let { return listOf(ack(p, msg, false, it, now)) }
        val on = msg.bool("on")
        if (on && p.stamina <= 1.0) return listOf(ack(p, msg, false, "no_stamina", now))
        p.sprinting = on
        if (on) p.healUntil = 0
        dirty = true
        return listOf(ack(p, msg, true, if (on) "sprinting" else "stopped", now))
    }

    // ---------------------------------------------------------------- damage / elimination

    private fun damagePlayer(v: PlayerState, a: PlayerState, dmg: Int, now: Long, wid: String, dist: Double, out: MutableList<Outbound>) {
        v.healUntil = 0 // taking damage interrupts medical channel
        var rest = dmg
        val s = min(v.shield, rest)
        v.shield -= s; rest -= s
        v.hp -= rest
        v.damagers[a.id] = now
        out.add(Outbound(Proto.ALL, Message.of(Proto.HIT, "a" to a.id, "v" to v.id, "dmg" to dmg, "hp" to max(0, v.hp), "sh" to v.shield, "w" to wid, "d10" to (dist * 10).roundToInt())))
        if (v.hp <= 0) {
            v.hp = 0
            eliminate(v, a, wid, now, out)
        }
    }

    private fun eliminate(v: PlayerState, k: PlayerState, wid: String, now: Long, out: MutableList<Outbound>) {
        if (!v.alive) return // elimination happens exactly once
        v.alive = false
        v.deaths++
        v.reloadUntil = 0
        v.healUntil = 0
        v.sprinting = false
        v.respawnAt = if (settings.respawnSec > 0) now + settings.respawnSec * 1000L else 0L
        val teamKill = k.id != v.id && sameTeam(v, k)
        if (!teamKill && k.id != v.id) k.kills++
        val assisters = ArrayList<Int>()
        for ((id, t) in v.damagers) {
            val q = players[id] ?: continue
            if (id != k.id && id != v.id && now - t <= PlayerRules.ASSIST_WINDOW_MS && !sameTeam(q, v)) { q.assists++; assisters.add(id) }
        }
        v.damagers.clear()
        out.add(Outbound(Proto.ALL, Message.of(Proto.ELIM, "k" to k.id, "v" to v.id, "w" to wid, "as" to assisters.joinToString(","), "tk" to teamKill)))
        checkEnd(now, out)
        dirty = true
    }

    private fun checkEnd(now: Long, out: MutableList<Outbound>) {
        if (phase != Phase.RUNNING) return
        val lim = settings.scoreLimit
        if (settings.mode == MatchMode.SQUAD) {
            for (t in 1..settings.teamCount) if (teamScore(t) >= lim) { endMatch("score_limit", now, out); return }
        } else if (players.values.any { it.kills >= lim }) { endMatch("score_limit", now, out); return }
        if (settings.respawnSec == 0) {
            val alive = players.values.filter { it.alive && it.connected }
            val groups = if (settings.mode == MatchMode.SQUAD) alive.map { it.team }.toSet().size else alive.size
            if (groups <= 1) endMatch("last_standing", now, out)
        }
    }

    fun teamScore(team: Int): Int = players.values.filter { it.team == team }.sumOf { it.kills }

    fun endMatch(reason: String, now: Long, out: MutableList<Outbound>) {
        if (phase != Phase.RUNNING) return
        phase = Phase.ENDED
        endReason = reason
        for (p in players.values) out.addAll(deleteSelfProfile(p, withdrawConsent = false))
        selfProfiles.clear()
        out.add(Outbound(Proto.ALL, Message.of(Proto.END, "reason" to reason)))
        out.addAll(snapshots(now))
    }

    fun disconnected(id: Int, now: Long): List<Outbound> {
        val out = ArrayList<Outbound>()
        removeOrDisconnect(id, now, out)
        return out
    }

    private fun removeOrDisconnect(id: Int, now: Long, out: MutableList<Outbound>) {
        val p = players[id] ?: return
        if (phase == Phase.LOBBY && id != hostId) {
            out.addAll(deleteSelfProfile(p, withdrawConsent = true))
            players.remove(id)
        } else {
            p.connected = false
            p.disconnectedAt = now
            p.sprinting = false
            p.healUntil = 0
            pendingGrenades.removeAll { it.attacker == id }
        }
        dirty = true
        checkEnd(now, out)
    }

    // ---------------------------------------------------------------- time

    fun tick(now: Long): List<Outbound> {
        val out = ArrayList<Outbound>()
        val prevTickMs = lastTickMs
        lastTickMs = now
        if (phase == Phase.RUNNING) {
            if (now >= endAtMs) endMatch("time", now, out)
        }
        if (phase == Phase.RUNNING) {
            val dtSec = max(0L, now - prevTickMs).coerceAtMost(1000L) / 1000.0
            // grenade explosions (host-timed fuse)
            val exploded = pendingGrenades.filter { now >= it.explodeAt }
            pendingGrenades.removeAll(exploded)
            for (g in exploded) {
                val a = players[g.attacker]; val v = players[g.target]
                if (a != null && v != null && v.alive && now >= v.invulnUntil) {
                    out.add(Outbound(Proto.ALL, Message.of(Proto.BOOM, "a" to a.id, "v" to v.id, "dmg" to PlayerRules.GRENADE_DAMAGE)))
                    damagePlayer(v, a, PlayerRules.GRENADE_DAMAGE, now, "grenade", g.distM, out)
                    dirty = true
                }
            }
            for (p in players.values) {
                // stamina drain/regen; empty stamina forces sprint off
                if (p.sprinting && p.alive) {
                    p.stamina = max(0.0, p.stamina - PlayerRules.STAMINA_DRAIN_PER_SEC * dtSec)
                    if (p.stamina <= 0.0) { p.sprinting = false; dirty = true }
                } else if (p.stamina < PlayerRules.STAMINA_MAX) {
                    p.stamina = min(PlayerRules.STAMINA_MAX, p.stamina + PlayerRules.STAMINA_REGEN_PER_SEC * dtSec)
                }
                // medical channel completion
                if (p.healUntil in 1..now) {
                    p.healUntil = 0
                    if (p.alive && p.hp < PlayerRules.MAX_HP) {
                        val amt = min(PlayerRules.MEDICAL_HEAL, PlayerRules.MAX_HP - p.hp)
                        p.hp += amt
                        out.add(Outbound(Proto.ALL, Message.of(Proto.HEAL, "p" to p.id, "amt" to amt, "hp" to p.hp)))
                        dirty = true
                    }
                }
                if (p.reloadUntil in 1..now) {
                    p.ammo[p.reloadSlot] = weapon(p.weaponId(p.reloadSlot)).magazine
                    p.reloadUntil = 0
                    dirty = true
                }
                if (!p.alive && p.respawnAt > 0 && now >= p.respawnAt && p.connected) {
                    p.alive = true; p.hp = PlayerRules.MAX_HP; p.shield = PlayerRules.START_SHIELD
                    p.ammo[0] = weapon(p.primary).magazine; p.ammo[1] = weapon(WeaponCatalog.SIDEARM_ID).magazine
                    p.grenades = PlayerRules.START_GRENADES; p.medical = PlayerRules.START_MEDICAL; p.flashbangs = PlayerRules.START_FLASH; p.smokes = PlayerRules.START_SMOKE
                    p.stamina = PlayerRules.STAMINA_MAX; p.sprinting = false; p.healUntil = 0
                    p.invulnUntil = now + PlayerRules.RESPAWN_INVULN_MS
                    p.respawnAt = 0
                    out.add(Outbound(Proto.ALL, Message.of(Proto.SPAWN, "p" to p.id)))
                    dirty = true
                }
            }
        }
        val expired = selfProfiles.entries.filter { (id, pkg) ->
            val profile = SelfEnrollment.decode(pkg)
            profile == null || !profile.isUsable(now, code) || players[id]?.visualConsent != true
        }.map { it.key }
        for (id in expired) players[id]?.let { out.addAll(deleteSelfProfile(it, withdrawConsent = false)) }
        if (now - lastSnapMs >= 1000 || (dirty && now - lastSnapMs >= 250)) out.addAll(snapshots(now))
        return out
    }

    // ---------------------------------------------------------------- snapshots (built per recipient)

    fun snapshots(now: Long): List<Outbound> {
        lastSnapMs = now
        dirty = false
        snapSeq++
        return players.values.filter { it.connected }.map { Outbound(it.id, snapshot(it.id, now)) }
    }

    fun snapshot(forId: Int, now: Long): Message {
        val f = LinkedHashMap<String, Any>()
        f["seq"] = snapSeq
        f["phase"] = phase.name
        f["left"] = if (phase == Phase.RUNNING) max(0L, (endAtMs - now) / 1000) else if (phase == Phase.LOBBY) settings.durationSec.toLong() else 0L
        f["why"] = endReason
        for ((k, v) in settings.toFields()) f[k] = v
        f["ts"] = (1..settings.teamCount).joinToString(",") { "$it:${teamScore(it)}" }
        f["code"] = code
        f["n"] = players.size
        val me = players[forId]
        var i = 0
        for (p in players.values) {
            var flags = 0
            if (p.alive) flags = flags or 1
            if (p.connected) flags = flags or 2
            if (p.ready) flags = flags or 4
            if (p.reloadUntil > now) flags = flags or 8
            if (p.visualConsent) flags = flags or 16
            if (p.sprinting) flags = flags or 32
            if (p.healUntil > now) flags = flags or 64
            if (p.selfEnrolled) flags = flags or 128
            f["p$i"] = "${p.id},${p.team},${p.hp},${p.shield},${p.ammo[0]},${p.ammo[1]},${p.activeSlot},${p.kills},${p.deaths},${p.assists},$flags,${p.grenades},${p.medical},${p.stamina.toInt()},${p.flashbangs},${p.smokes},${p.selfProfileViews}"
            f["n$i"] = p.name
            f["w$i"] = p.primary
            i++
        }
        if (me != null) f["me"] = "${max(0L, me.respawnAt - now)},${if (now < me.invulnUntil) 1 else 0}"
        return Message.of(Proto.SNAP, *f.map { it.key to it.value }.toTypedArray())
    }
}
