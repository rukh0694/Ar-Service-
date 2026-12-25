package care.app

import care.core.*
import care.net.ClientNode
import care.net.HostNode

fun MainActivity.buildResults(s: MatchSession, hostLost: Boolean) {
    val link = s.link
    val v = link?.mirror?.view
    val (root, c) = Ui.page(this, "Podium", "Match complete • synchronized final state", prefs.largeText) { leaveMatch() }
    if (v == null || link == null) {
        c.addView(Ui.note(this, "No match data was received."), Ui.lp())
        c.addView(Ui.btn(this, "Back to menu", true, true) { leaveMatch() }, Ui.lp(top = 12))
        setScreen("results", root); return
    }
    visualService.purge("match ended")
    if (hostLost) c.addView(Ui.note(this, "Connection to the host was lost, so the match ended safely. Showing the last state received.", Ui.YELLOW), Ui.lp())
    val why = when (v.endReason) {
        "time" -> "Time limit reached"; "score_limit" -> "Score limit reached"; "last_standing" -> "Last team/player standing"
        "host_left", "host_ended" -> "Host ended the match"; else -> if (hostLost) "Connection lost" else v.endReason
    }
    val card = Ui.card(this)
    val summary: String
    if (v.settings.mode == MatchMode.SQUAD) {
        val best = v.teamScores.maxByOrNull { it.value }
        val tie = v.teamScores.values.count { it == best?.value } > 1
        card.addView(Ui.tv(this, if (tie || best == null) "DRAW" else "${Ui.teamName(best.key).uppercase()} WINS", 26f, if (tie || best == null) Ui.TEXT else Ui.teamColor(best.key), true))
        summary = v.teamScores.entries.sortedBy { it.key }.joinToString("  ") { "${Ui.teamName(it.key)} ${it.value}" }
    } else {
        val top = v.players.maxByOrNull { it.kills }
        card.addView(Ui.tv(this, if (top == null) "MATCH COMPLETE" else "${top.name} WINS", 26f, Ui.ACCENT, true))
        summary = "Top score ${top?.kills ?: 0}"
    }
    card.addView(Ui.note(this, "MATCH COMPLETE • $summary\n$why", Ui.TEXT))
    c.addView(card, Ui.lp(top = 8))


    val podium = Ui.card(this)
    podium.addView(Ui.tv(this, "🏆 PODIUM", 18f, Ui.YELLOW, true))
    val medals = listOf("🥇", "🥈", "🥉")
    Podium.top3(v.players).forEachIndexed { i, p ->
        podium.addView(Ui.tv(this, "${medals.getOrElse(i){"•"}} ${p.name} — ${WeaponCatalog.get(p.weapon).name}", 17f, Ui.TEXT, true), Ui.lp(top = 6))
        podium.addView(Ui.note(this, "${p.kills} eliminations • ${p.deaths} deaths • ${p.assists} assists"))
    }
    c.addView(podium, Ui.lp(top = 12))
    val stats = Ui.card(this)
    stats.addView(Ui.tv(this, "Player stats  (K / D / A)", 15f, Ui.ACCENT, true))
    for (p in v.players.sortedByDescending { it.kills }) {
        val teamText = if (v.settings.mode == MatchMode.SQUAD) " [${Ui.teamName(p.team)}]" else ""
        val total = p.deaths
        val surv = if (total == 0) "survived all match" else "eliminated $total time(s)"
        stats.addView(Ui.tv(this, "${p.name}$teamText${if (p.id == link.myId) " (you)" else ""}  ${p.kills} / ${p.deaths} / ${p.assists}", 14f, if (v.settings.mode == MatchMode.SQUAD) Ui.teamColor(p.team) else Ui.TEXT), Ui.lp(top = 6))
        stats.addView(Ui.note(this, surv + if (!p.connected) " • disconnected" else ""))
    }
    c.addView(stats, Ui.lp(top = 12))

    val log = (link.mirror.eventLog()).filter { it.kind == "ELIM" }
    val ev = Ui.card(this)
    ev.addView(Ui.tv(this, "Event summary (host-confirmed)", 15f, Ui.ACCENT, true))
    ev.addView(Ui.note(this, "${log.count { it.kind == "ELIM" }} eliminations"))
    for (e in log.takeLast(12)) ev.addView(Ui.note(this, e.text))
    c.addView(ev, Ui.lp(top = 12))

    val net = Ui.card(this)
    net.addView(Ui.tv(this, "Network summary", 15f, Ui.ACCENT, true))
    val m = link.mirror
    val txt = if (link is ClientNode) "Latency avg ${link.avgRttMs.let { if (it < 0) "?" else "%.0f ms".format(it) }}, worst ${"%.0f".format(link.maxRttMs)} ms • connection drops ${link.drops} • reconnects ${link.reconnects} • snapshots ${m.snapshotsReceived} • host-rejected actions ${m.rejectedByHost}"
    else "Hosted ${v.players.size} player(s) • snapshots delivered ${m.snapshotsReceived} • malformed packets ignored ${(link as HostNode).malformed}"
    net.addView(Ui.note(this, txt, Ui.TEXT))
    c.addView(net, Ui.lp(top = 12))

    // local history (stats only; nothing leaves the phone)
    val mine = v.player(link.myId)
    if (mine != null && !hostLost) {
        val stamp = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        val line = "$stamp • ${if (v.settings.mode == MatchMode.SQUAD) "Squad" else "FFA"} • $summary • you ${mine.kills}/${mine.deaths}/${mine.assists}"
        if (prefs.history().firstOrNull() != line) {
            prefs.addHistory(line)
            val won = Podium.ranked(v.players).firstOrNull()?.id == link.myId
            val xpGain = Progression.xpFor(mine.kills, mine.assists, won)
            val coinGain = Progression.coinsFor(mine.kills, won)
            prefs.xp += xpGain; prefs.coins += coinGain
            val reward = Ui.card(this)
            reward.addView(Ui.tv(this, "Rewards", 16f, Ui.ACCENT, true))
            reward.addView(Ui.note(this, "+$xpGain XP • +$coinGain C-Coins • Level ${Progression.levelForXp(prefs.xp)} ${Progression.title(Progression.levelForXp(prefs.xp))}", Ui.TEXT))
            c.addView(reward, Ui.lp(top = 12))
        }
    }

    if (link is HostNode) {
        c.addView(Ui.btn(this, "REMATCH (back to lobby)", true, true) { link.rematch(); showLobby() }, Ui.lp(top = 14))
    } else {
        c.addView(Ui.note(this, "Waiting for the host? If the host starts a rematch you can return to the lobby."), Ui.lp(top = 12))
        c.addView(Ui.btn(this, "Return to lobby (rematch)", !hostLost && !(v.endReason == "host_left")) { showLobby() }, Ui.lp(top = 6))
    }
    c.addView(Ui.btn(this, "Exit to menu") { leaveMatch() }, Ui.lp(top = 10))
    setScreen("results", root)
}
