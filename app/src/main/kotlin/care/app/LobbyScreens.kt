package care.app

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import care.core.*
import care.net.ClientNode
import care.net.HostNode
import care.net.LinkStatus
import care.net.NetUtil

fun MainActivity.showPlay() {
    val (root, c) = Ui.page(this, "Play", "Squad matchmaking • offline Wi-Fi / hotspot • no internet", prefs.largeText) { showMenu() }
    val ips = NetUtil.localIPv4()
    val card = Ui.card(this)
    card.addView(Ui.tv(this, "How to connect", 15f, Ui.ACCENT, true))
    card.addView(Ui.note(this, "All players must be on the same Wi-Fi network, or join the hotspot of one phone. No internet is needed. Your address: ${if (ips.isEmpty()) "none yet - connect to Wi-Fi or enable hotspot" else ips.joinToString()}", Ui.TEXT))
    c.addView(card, Ui.lp(top = 8))
    c.addView(Ui.btn(this, "SOLO\nSkybot waves in your room • boss every 5 waves • 1 player", true, true) { showSoloSetup() }, Ui.lp(top = 12))
    c.addView(Ui.btn(this, "FREE FOR ALL\nCreate squad room • everyone for themselves", true, true) { showCreatePreset(MatchMode.FFA) }, Ui.lp(top = 12))
    c.addView(Ui.btn(this, "TEAMS\nCreate squad room • Blue vs Red", true, true) { showCreatePreset(MatchMode.SQUAD) }, Ui.lp(top = 10))
    c.addView(Ui.btn(this, "JOIN SQUAD\nNearby squads appear automatically, or enter 4-letter code") { showJoin() }, Ui.lp(top = 10))
    setScreen("play", root)
}

/** Shared rules editor. Mutates [holder] and reports each change. */
private fun MainActivity.rulesForm(holder: Array<MatchSettings>, onChange: (MatchSettings) -> Unit): LinearLayout {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    fun upd(s: MatchSettings) { holder[0] = s; onChange(s) }
    val mode = Ui.btn(this, "Mode: " + if (holder[0].mode == MatchMode.SQUAD) "Squad Match" else "Free For All") {}
    mode.setOnClickListener {
        upd(holder[0].copy(mode = if (holder[0].mode == MatchMode.SQUAD) MatchMode.FFA else MatchMode.SQUAD))
        mode.text = "Mode: " + if (holder[0].mode == MatchMode.SQUAD) "Squad Match" else "Free For All"
    }
    box.addView(mode, Ui.lp())
    val idb = Ui.btn(this, "Identification: " + if (holder[0].idMode == IdMode.VISUAL) "Visual ID (marker-free)" else "Marker codes (temporary comparison)") {}
    idb.setOnClickListener {
        upd(holder[0].copy(idMode = if (holder[0].idMode == IdMode.VISUAL) IdMode.MARKER else IdMode.VISUAL))
        idb.text = "Identification: " + if (holder[0].idMode == IdMode.VISUAL) "Visual ID (marker-free)" else "Marker codes (temporary comparison)"
    }
    box.addView(idb, Ui.lp(top = 8))
    box.addView(Ui.note(this, "Visual ID detects people and body points, then matches chest/leg clothing appearance. No facial recognition and no markers. Self-Enrollment is primary: each player registers only themselves and shares numeric descriptors through the host. Marker codes remain only temporarily for comparison."), Ui.lp())
    val enroll = Ui.btn(this, "Enrollment: " + if (holder[0].selfEnrollRequired) "Self-Enroll + Share (primary)" else "Manual fallback register others") {}
    enroll.setOnClickListener {
        upd(holder[0].copy(selfEnrollRequired = !holder[0].selfEnrollRequired))
        enroll.text = "Enrollment: " + if (holder[0].selfEnrollRequired) "Self-Enroll + Share (primary)" else "Manual fallback register others"
    }
    box.addView(enroll, Ui.lp(top = 8))
    box.addView(Ui.stepper(this, "Visual hit range cap", holder[0].visualMaxRangeM, 3, 60, 1, { "$it m" }) { upd(holder[0].copy(visualMaxRangeM = it)) }, Ui.lp(top = 4))
    box.addView(Ui.stepper(this, "Teams (Squad)", holder[0].teamCount, 2, 4, 1) { upd(holder[0].copy(teamCount = it)) }, Ui.lp(top = 8))
    box.addView(Ui.stepper(this, "Time", holder[0].durationSec / 60, 1, 60, 1, { "$it min" }) { upd(holder[0].copy(durationSec = it * 60)) }, Ui.lp(top = 8))
    box.addView(Ui.stepper(this, "Score limit", holder[0].scoreLimit, 1, 100, 1, { "$it kills" }) { upd(holder[0].copy(scoreLimit = it)) }, Ui.lp(top = 8))
    box.addView(Ui.stepper(this, "Respawn", holder[0].respawnSec, 0, 60, 5, { if (it == 0) "off" else "$it s" }) { upd(holder[0].copy(respawnSec = it)) }, Ui.lp(top = 8))
    box.addView(Ui.stepper(this, "Marker size", holder[0].markerSizeCm, 5, 100, 5, { "$it cm" }) { upd(holder[0].copy(markerSizeCm = it)) }, Ui.lp(top = 8))
    box.addView(Ui.stepper(this, "Max players", holder[0].maxPlayers, 2, 24, 1) { upd(holder[0].copy(maxPlayers = it)) }, Ui.lp(top = 8))
    val even = Ui.btn(this, "Armory Rules: " + if (holder[0].evenFooting) "Even Footing (base optics)" else "Gunsmith optics count") {}
    even.setOnClickListener { upd(holder[0].copy(evenFooting = !holder[0].evenFooting)); even.text = "Armory Rules: " + if (holder[0].evenFooting) "Even Footing (base optics)" else "Gunsmith optics count" }
    box.addView(even, Ui.lp(top = 8))
    val ff = Ui.btn(this, "Friendly fire: " + if (holder[0].friendlyFire) "ON" else "OFF") {}
    ff.setOnClickListener { upd(holder[0].copy(friendlyFire = !holder[0].friendlyFire)); ff.text = "Friendly fire: " + if (holder[0].friendlyFire) "ON" else "OFF" }
    box.addView(ff, Ui.lp(top = 8))
    return box
}

fun MainActivity.showCreatePreset(mode: MatchMode) { showCreate(mode) }
fun MainActivity.showCreate(presetMode: MatchMode? = null) {
    val (root, c) = Ui.page(this, "Create Squad", "Host opens the squad room and sets Armory Rules", prefs.largeText) { showPlay() }
    val holder = arrayOf(MatchSettings(markerSizeCm = prefs.markerCm, mode = presetMode ?: MatchMode.SQUAD, idMode = IdMode.VISUAL))
    val card = Ui.card(this)
    card.addView(rulesForm(holder) { prefs.markerCm = it.markerSizeCm })
    c.addView(card, Ui.lp(top = 8))
    c.addView(Ui.note(this, "You (the host) also play as a normal player and can be on either team or eliminated. No one has to approve shots or kills."), Ui.lp(top = 8))
    val go = Ui.btn(this, "Create match and open lobby", true, true) {}
    go.setOnClickListener {
        go.isEnabled = false; go.text = "Creating…"
        val s = MatchSession(this, prefs, visualService)
        Thread {
            try {
                s.createMatch(holder[0])
                runOnUiThread { session = s; showLobby() }
            } catch (e: Exception) {
                Diag.log("net", "create failed: ${e.message}")
                runOnUiThread { toast("Could not create match: ${e.message}"); go.isEnabled = true; go.text = "Create match and open lobby" }
            }
        }.start()
    }
    c.addView(go, Ui.lp(top = 12))
    setScreen("create", root)
}

fun MainActivity.showJoin() {
    val (root, c) = Ui.page(this, "Join Squad", "Nearby squads auto-appear • or enter the 4-letter code", prefs.largeText) { session?.shutdown(); session = null; showPlay() }
    val s = session ?: MatchSession(this, prefs, visualService).also { session = it }
    s.beginDiscovery()
    val code = Ui.edit(this, "Match code", prefs.lastCode, caps = true)
    c.addView(code, Ui.lp(top = 8))
    val ip = Ui.edit(this, "Host IP (optional, if discovery is blocked)", prefs.lastIp)
    c.addView(ip, Ui.lp(top = 8))
    val status = Ui.note(this, "")
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val joinBtn = Ui.btn(this, "Join", true, true) {}
    joinBtn.setOnClickListener {
        val cd = code.text.toString().trim().uppercase()
        if (cd.length != 4) { toast("Enter the 4-letter code"); return@setOnClickListener }
        prefs.lastCode = cd; prefs.lastIp = ip.text.toString().trim()
        val manual = ip.text.toString().trim()
        val hit = s.found.values.firstOrNull { it.code.equals(cd, true) }
        val target = if (manual.isNotEmpty()) Pair(manual, care.core.Proto.TCP_PORT) else hit?.let { Pair(it.host, it.tcpPort) }
        if (target == null) { toast("Match $cd not found yet - check Wi-Fi/hotspot, or type the host IP"); return@setOnClickListener }
        s.stopDiscovery()
        s.join(target.first, target.second, cd)
        showLobby()
    }
    c.addView(joinBtn, Ui.lp(top = 10))
    c.addView(status, Ui.lp(top = 6))
    c.addView(Ui.tv(this, "Matches found on this network", 14f, Ui.ACCENT, true), Ui.lp(top = 12))
    c.addView(list)
    val loop = object : Runnable {
        override fun run() {
            if (screen != "join") return
            list.removeAllViews()
            val typed = code.text.toString().trim().uppercase()
            val found = s.found.values.filter { System.currentTimeMillis() - it.seenMs < 4000 }
            for (f in found) {
                val ok = typed.equals(f.code, true)
                val b = Ui.btn(this@showJoin, "${f.name}'s match  (${f.players}/${f.max})" + if (ok) "  - code matches" else "  - type its code to join", ok) {
                    prefs.lastCode = f.code; s.stopDiscovery(); s.join(f.host, f.tcpPort, f.code); showLobby()
                }
                list.addView(b, Ui.lp(top = 6))
            }
            status.text = s.discoveryError()?.let { "Discovery unavailable ($it). Type the host IP instead." }
                ?: if (found.isEmpty()) "Searching for matches… If none appear, check you are on the same Wi-Fi/hotspot, or type the host IP above." else "${found.size} match(es) found"
            handler.postDelayed(this, 700)
        }
    }
    setScreen("join", root)
    handler.post(loop)
}

private fun readyStatus(p: PlayerView) = if (!p.connected) "offline" else if (p.ready) "READY" else "not ready"

fun MainActivity.showLobby() {
    val s = session ?: return showMenu()
    val link = s.link ?: return showMenu()
    val host = link.isHost
    val (root, c) = Ui.page(this, "Squad Room", if (host) "You are host • share the code" else "Waiting for host to start match", prefs.largeText) { confirmLeave() }
    val head = Ui.card(this)
    val codeView = Ui.tv(this, "SQUAD CODE  ${s.code}", 30f, Ui.ACCENT, true)
    head.addView(codeView)
    val statusView = Ui.note(this, "", Ui.TEXT)
    head.addView(statusView)
    if (host) {
        val ips = NetUtil.localIPv4()
        head.addView(Ui.note(this, "Players enter this code. If discovery is blocked they can type your IP: ${if (ips.isEmpty()) "(connect to Wi-Fi or enable hotspot)" else ips.joinToString()}"))
    }
    c.addView(head, Ui.lp(top = 8))
    c.addView(Ui.note(this, "Safety: play only in a safe open area; stay aware of your surroundings; never play near roads or traffic.", Ui.YELLOW), Ui.lp(top = 6))

    val rosterBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    c.addView(rosterBox, Ui.lp(top = 8))
    val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    c.addView(actions, Ui.lp(top = 8))
    val startNote = Ui.note(this, "")
    var rulesBuilt = false
    var lastRosterSig = ""

    fun rebuild(v: MatchView?) {
        val me = v?.player(link.myId)
        val sig = v?.players?.joinToString(";") { "${it.id},${it.team},${it.ready},${it.connected},${it.weapon},${it.name},${it.visualConsent},${it.selfEnrolled},${it.selfProfileViews}" } + (v?.settings?.idMode) + "|" + (v?.settings?.mode) + (host.toString())
        if (sig == lastRosterSig) return
        lastRosterSig = sig ?: ""
        rosterBox.removeAllViews()
        val card = Ui.card(this)
        card.addView(Ui.tv(this, "Players (${v?.players?.size ?: 0}/${v?.settings?.maxPlayers ?: 0})", 15f, Ui.ACCENT, true))
        v?.players?.forEach { p ->
            val row = Ui.row(this)
            val team = if (v.settings.mode == MatchMode.SQUAD) Ui.teamName(p.team) else "—"
            val t = Ui.tv(this, "#${p.id}  ${p.name}${if (p.id == link.myId) " (you)" else ""}\n${team} • ${WeaponCatalog.get(p.weapon).name} • ${readyStatus(p)}${if (v.settings.idMode == IdMode.VISUAL) " • consent ${if (p.visualConsent) "✓" else "✗"} • self-enroll ${if (p.selfEnrolled) "shared ✓ ${p.selfProfileViews}v" else "waiting"}" else ""}", 13f, if (v.settings.mode == MatchMode.SQUAD) Ui.teamColor(p.team) else Ui.TEXT)
            row.addView(t, Ui.lp(0, Ui.WRAP, 0, 1f))
            if (host && v.settings.mode == MatchMode.SQUAD) {
                row.addView(Ui.btn(this, "Team") {
                    val next = p.team % v.settings.teamCount + 1
                    (link as HostNode).assignTeam(p.id, next)
                }.apply { minWidth = Ui.dp(72); minimumWidth = Ui.dp(72); minHeight = Ui.dp(40); minimumHeight = Ui.dp(40); textSize = 12f }, Ui.lp(Ui.WRAP, Ui.WRAP))
            }
            if (host && p.id != link.myId) {
                row.addView(Ui.btn(this, "Kick") { (link as HostNode).kick(p.id) }.apply { minWidth = Ui.dp(64); minimumWidth = Ui.dp(64); minHeight = Ui.dp(40); minimumHeight = Ui.dp(40); textSize = 12f }, Ui.lp(Ui.WRAP, Ui.WRAP).also { it.leftMargin = Ui.dp(4) })
            }
            card.addView(row, Ui.lp(top = 8))
        }
        rosterBox.addView(card)
        actions.removeAllViews()
        if (!host) {
            val ready = me?.ready == true
            actions.addView(Ui.btn(this, if (ready) "Ready ✓ (tap to cancel)" else "I'm ready", me != null, !ready) { link.lobby("ready" to !ready) })
        } else if (!rulesBuilt && v != null) {
            rulesBuilt = true
        }
        if (v?.settings?.idMode == IdMode.VISUAL) {
            val fc = Ui.card(this)
            fc.addView(Ui.tv(this, "Self-Enroll Visual ID (marker-free)", 15f, Ui.BLUE, true))
            val livePlayers = v.players.filter { it.connected }
            val shared = livePlayers.count { it.selfEnrolled }
            fc.addView(Ui.note(this, "Register only yourself, then share your numeric profile to the squad. Shared: $shared/${livePlayers.size}. Your status: ${if (me?.selfEnrolled == true) "shared ✓ ${me.selfProfileViews} views" else "not shared yet"}. Imported here: ${visualService.importedProfileIds().size}.", Ui.TEXT))
            fc.addView(Ui.btn(this, "SELF-ENROLL / SHARE PROFILE", true, me?.selfEnrolled != true) { showVisualSetup() }, Ui.lp(top = 6))
            actions.addView(fc, Ui.lp(top = 8))
        }
        actions.addView(Ui.btn(this, "Armory (blaster)") { showLoadout() }, Ui.lp(top = 8))
        actions.addView(Ui.btn(this, "Gunsmith (attachments)") { showGunsmith() }, Ui.lp(top = 8))
        actions.addView(Ui.btn(this, "Show my marker #${link.myId}", link.myId >= 0) { showMarker(link.myId) }, Ui.lp(top = 8))
        if (host && v != null) {
            val holder = arrayOf(v.settings)
            val rc = Ui.card(this)
            rc.addView(Ui.tv(this, "Rules (host)", 15f, Ui.ACCENT, true))
            rc.addView(rulesForm(holder) { (link as HostNode).updateSettings(it) }, Ui.lp(top = 6))
            actions.addView(rc, Ui.lp(top = 12))
            val live = v.players.filter { it.connected }
            val others = live.filter { it.id != link.myId }
            val teams = live.map { it.team }.toSet().size
            val why = when {
                live.size < 2 -> "Need at least 2 players."
                v.settings.mode == MatchMode.SQUAD && teams < 2 -> "Need players on at least 2 teams."
                others.any { !it.ready } -> "Waiting for: ${others.filter { !it.ready }.joinToString { it.name }}"
                v.settings.idMode == IdMode.VISUAL && live.any { !it.visualConsent } -> "Visual ID needs consent from: ${live.filter { !it.visualConsent }.joinToString { it.name }} (or switch to Marker codes)"
                v.settings.idMode == IdMode.VISUAL && v.settings.selfEnrollRequired && live.any { !it.selfEnrolled } -> "Self-enrollment not shared yet: ${live.filter { !it.selfEnrolled }.joinToString { it.name }} (or host switches to Manual fallback / Marker codes)"
                else -> ""
            }
            actions.addView(Ui.btn(this, "▶ START MATCH", why.isEmpty(), true) {
                val err = (link as HostNode).startMatch()
                if (err != null) toast("Cannot start: $err")
            }, Ui.lp(top = 12))
            if (why.isNotEmpty()) actions.addView(Ui.note(this, why, Ui.YELLOW))
        }
        actions.addView(Ui.btn(this, "Leave lobby") { confirmLeave() }, Ui.lp(top = 12))
    }

    val loop = object : Runnable {
        override fun run() {
            if (screen != "lobby") return
            val v = link.mirror.view
            if (link is ClientNode) {
                val st = link.status
                if (st == LinkStatus.JOINED && !s.loadoutSent) s.sendLoadout()
                statusView.text = when (st) {
                    LinkStatus.CONNECTING -> "Connecting to host…"
                    LinkStatus.JOINED -> "Connected" + if (link.rttMs >= 0) " • ${link.rttMs.toInt()} ms" else ""
                    LinkStatus.RECONNECTING -> "Connection lost - reconnecting…"
                    LinkStatus.REJECTED -> "Rejected by host: ${friendly(link.statusReason)}"
                    LinkStatus.HOST_LOST -> "Could not reach the host (${link.statusReason.ifEmpty { "no response" }}). Check Wi-Fi and the match code."
                    LinkStatus.CLOSED -> "Closed"
                }
                if (st == LinkStatus.REJECTED || st == LinkStatus.HOST_LOST) { statusView.setTextColor(Ui.RED); handler.postDelayed(this, 700); return }
            } else statusView.text = "${(link as HostNode).playerCount()} player(s) connected • advertising on the local network"
            if (v?.settings?.idMode == IdMode.VISUAL) { visualService.syncConsent(v); visualService.syncProfiles(link.mirror.profiles, v) } else visualService.purge("marker mode")
            rebuild(v)
            if (v != null && v.phase == Phase.RUNNING) { startGame(); return }
            handler.postDelayed(this, 500)
        }
    }
    setScreen("lobby", root)
    handler.post(loop)
}

private fun friendly(reason: String) = when (reason) {
    "wrong_code" -> "wrong match code"; "full" -> "match is full"; "in_progress" -> "match already started"
    "version_mismatch" -> "app versions differ - install the same build on every phone"; "kicked" -> "removed by the host"; else -> reason
}
