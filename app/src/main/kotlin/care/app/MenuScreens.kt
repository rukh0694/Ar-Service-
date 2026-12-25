package care.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import care.core.*
import care.net.NetUtil

fun MainActivity.showSafety(first: Boolean = false) {
    val (root, c) = Ui.page(this, "Play safely", "Read before your first match", prefs.largeText, if (first) null else { { showMenu() } })
    val card = Ui.card(this)
    card.addView(Ui.tv(this, "CARE is a virtual game. Weapons are not real and do not touch the real world.", 15f))
    card.addView(Ui.note(this, "• Play only in a safe open area, away from roads, traffic, stairs and other hazards.\n• Stay aware of your surroundings. Never play while crossing a road or near traffic.\n• Stop at once if looking through the camera makes it unsafe to move.\n• Take breaks; phones can get hot during camera use.", Ui.TEXT))
    c.addView(card, Ui.lp(top = 8))
    val priv = Ui.card(this)
    priv.addView(Ui.tv(this, "Privacy", 16f, Ui.ACCENT, true))
    priv.addView(Ui.note(this, "\u2022 Visual ID detects people and body points on this phone and matches chest/leg clothing appearance against players registered for this match. It does not use facial recognition, markers or wearable equipment. Appearance numbers stay in memory on this phone, are never uploaded, and are deleted at match end or when consent is withdrawn.\n\u2022 Marker Mode remains temporarily available for comparison and identifies players by printed codes.\n\u2022 Camera frames are analysed on this phone and are never uploaded, stored or sent to other players.\n\u2022 Matches run over your local Wi-Fi or hotspot. No account, cloud or internet service is used.\n\u2022 Only small settings and a short match history are stored on this phone."))
    c.addView(priv, Ui.lp(top = 12))
    c.addView(Ui.btn(this, if (first) "I understand - continue" else "OK", true, true) { prefs.safetyAccepted = true; showMenu() }, Ui.lp(top = 16))
    setScreen("safety", root)
}


fun MainActivity.showMenu() {
    val (root, c) = Ui.page(this, "CARE", "Real-room AR laser tag • offline • ${caps.model}", prefs.largeText)
    val level = Progression.levelForXp(prefs.xp)
    val hero = Ui.card(this)
    hero.addView(Ui.tv(this, prefs.playerName, 24f, Ui.TEXT, true))
    hero.addView(Ui.note(this, "Level $level • ${Progression.title(level)} • ${prefs.xp} XP • ${prefs.coins} C-Coins", Ui.ACCENT))
    val w = WeaponCatalog.get(prefs.weapon)
    hero.addView(Ui.note(this, "Equipped: ${w.name} (${w.rarity}) • ${AttachmentCatalog.get(prefs.attachment("Optic")).name} • Gear: ${prefs.gearChoice.uppercase()}", Ui.TEXT))
    hero.addView(Ui.btn(this, "▶  PLAY", true, true) { showPlay() }, Ui.lp(top = 10))
    val row1 = Ui.row(this)
    row1.addView(Ui.btn(this, "FREE FOR ALL") { showCreatePreset(MatchMode.FFA) }, Ui.lp(0, Ui.WRAP, 0, 1f))
    row1.addView(Ui.btn(this, "TEAMS 3v3") { showCreatePreset(MatchMode.SQUAD) }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
    hero.addView(row1, Ui.lp(top = 8))
    hero.addView(Ui.btn(this, "SOLO  •  skybot waves + boss", true, true) { showSoloSetup() }, Ui.lp(top = 8))
    hero.addView(Ui.btn(this, "JOIN SQUAD  •  enter 4-letter code") { showJoin() }, Ui.lp(top = 8))
    c.addView(hero, Ui.lp(top = 8))
    fun item(title: String, sub: String, onClick: () -> Unit) {
        val b = Ui.btn(this, "$title\n$sub") { onClick() }; b.textAlignment = View.TEXT_ALIGNMENT_VIEW_START; c.addView(b, Ui.lp(top = 10))
    }
    item("ARMORY", "12 original blasters • rarity • stats") { showLoadout() }
    item("GUNSMITH", "Optic, muzzle, magazine, grip, stock, tactical") { showGunsmith() }
    item("GEAR", "Grenade / Flashbang / Smoke selection") { showGear() }
    item("MARKERS", "Temporary comparison mode marker") { showMarker(session?.link?.myId?.takeIf { it >= 0 } ?: 0) }
    item("SETTINGS", "Graphics, HUD editor, controls, diagnostics") { showSettings() }
    item("DEVICE CHECK", "Camera, Visual ID model, sensors, network") { showDeviceCheck() }
    item("FEATURE STATUS", "Honest implemented / not-verified status") { showFeatureStatus() }
    item("SAFETY & PRIVACY", "Private space, consent, on-device Visual ID") { showSafety() }
    val hist = prefs.history()
    if (hist.isNotEmpty()) {
        val card = Ui.card(this); card.addView(Ui.tv(this, "Recent matches", 15f, Ui.ACCENT, true))
        for (h in hist.take(5)) card.addView(Ui.note(this, h)); c.addView(card, Ui.lp(top = 16))
    }
    setScreen("menu", root)
}

fun MainActivity.showGear() {
    val (root, c) = Ui.page(this, "Gear", "Long-press GEAR in match to cycle", prefs.largeText) { showMenu() }
    for ((id, title, note) in listOf(
        Triple("grenade", "Grenade x2", "Host-validated blast damage on identified target."),
        Triple("flash", "Flashbang x1", "Whiteout effect broadcast to every phone. No damage."),
        Triple("smoke", "Smoke x1", "Blue smoke cloud blocks sight for reload/escape. No damage."))) {
        val card = Ui.card(this)
        card.addView(Ui.tv(this, title + if (prefs.gearChoice == id) "  ✓ selected" else "", 17f, if (prefs.gearChoice == id) Ui.ACCENT else Ui.TEXT, true))
        card.addView(Ui.note(this, note))
        card.addView(Ui.btn(this, if (prefs.gearChoice == id) "Selected" else "Select", prefs.gearChoice != id) { prefs.gearChoice = id; showGear() }, Ui.lp(top = 6))
        c.addView(card, Ui.lp(top = 8))
    }
    setScreen("gear", root)
}

fun MainActivity.showGunsmith() {
    val (root, c) = Ui.page(this, "Gunsmith", "Original CARE attachments • Even Footing can disable optic advantage", prefs.largeText) { if (session != null) showLobby() else showMenu() }
    val w = WeaponCatalog.get(prefs.weapon)
    c.addView(Ui.note(this, "Building: ${w.name} • ${w.fireMode} • mag ${w.magazine} • damage ${w.damage} • optic ${w.opticZoom.toInt()}x base"), Ui.lp())
    for (slot in AttachmentCatalog.slots) {
        val card = Ui.card(this); card.addView(Ui.tv(this, slot.uppercase(), 15f, Ui.ACCENT, true))
        for (a in AttachmentCatalog.bySlot(slot)) {
            val sel = prefs.attachment(slot) == a.id
            card.addView(Ui.btn(this, "${a.name}${if (sel) " ✓" else ""}\n${a.note}", !sel, sel) { prefs.setAttachment(slot, a.id); showGunsmith() }, Ui.lp(top = 6))
        }
        c.addView(card, Ui.lp(top = 10))
    }
    c.addView(Ui.btn(this, "Weapon skin: ${prefs.weaponSkin}") {
        prefs.weaponSkin = when (prefs.weaponSkin) { "standard" -> "carbon"; "carbon" -> "desert"; "desert" -> "arctic"; "arctic" -> "neon"; "neon" -> "gilded"; else -> "standard" }; showGunsmith()
    }, Ui.lp(top = 12))
    setScreen("gunsmith", root)
}

fun MainActivity.showFeatureStatus() {
    val (root, c) = Ui.page(this, "Feature Status", "Honest status of every planned feature", prefs.largeText) { showMenu() }
    c.addView(Ui.note(this, "Green = implemented and covered by automated tests that run without a phone. Yellow = implemented but never verified on a real device. Red = not implemented."), Ui.lp())
    val feats = FeatureMatrix.load(this)
    var area = ""
    for (f in feats) {
        if (f.area != area) { area = f.area; c.addView(Ui.tv(this, area.uppercase(), 13f, Ui.MUTED, true), Ui.lp(top = 14)) }
        val card = Ui.card(this)
        card.addView(Ui.tv(this, f.name, 14f, Ui.TEXT, true))
        card.addView(Ui.tv(this, f.label, 12f, f.color, true))
        card.addView(Ui.note(this, f.note))
        c.addView(card, Ui.lp(top = 6))
    }
    setScreen("status", root)
}

fun MainActivity.showSettings() {
    val (root, c) = Ui.page(this, "Settings", "Graphics • Controls • Accessibility • Diagnostics", prefs.largeText) { showMenu() }
    val nameCard = Ui.card(this)
    nameCard.addView(Ui.tv(this, "Player name", 15f, Ui.ACCENT, true))
    val name = Ui.edit(this, "Name", prefs.playerName)
    nameCard.addView(name, Ui.lp(top = 6))
    nameCard.addView(Ui.btn(this, "Save name") { prefs.playerName = name.text.toString(); toast("Saved") }, Ui.lp(top = 6))
    c.addView(nameCard, Ui.lp(top = 8))

    val gfx = Ui.card(this)
    gfx.addView(Ui.tv(this, "Graphics profile", 15f, Ui.ACCENT, true))
    gfx.addView(Ui.note(this, "Recommended for this phone: ${caps.recommended.label}. Profiles change camera preview resolution, analysis size, anti-aliasing and visual effects. Damage, weapon range and hit rules are identical for every player."))
    val info = Ui.note(this, Profile.fromId(prefs.graphics)?.note ?: "")
    val rowv = Ui.row(this)
    for (p in Profile.values()) {
        rowv.addView(Ui.btn(this, p.shortLabel, true, prefs.graphics == p.id) { prefs.graphics = p.id; showSettings() }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.rightMargin = Ui.dp(4) })
    }
    gfx.addView(rowv, Ui.lp(top = 6)); gfx.addView(info)
    gfx.addView(Ui.note(this, "MAX is the Milestone M default: highest camera resolution, 4K textures, dense weapon geometry, PBR-style lighting, textured effects and no adaptive graphics downgrade. It can lag, heat the phone and drain battery. Lower profiles are still here if you want them; gameplay and hit rules never change."))
    c.addView(gfx, Ui.lp(top = 12))

    val ctl = Ui.card(this)
    ctl.addView(Ui.tv(this, "Controls & accessibility", 15f, Ui.ACCENT, true))
    ctl.addView(Ui.stepper(this, "HUD panel size", (prefs.hudScale * 100).toInt(), 80, 140, 10, { "$it%" }) { prefs.hudScale = it / 100f }, Ui.lp(top = 8))
    ctl.addView(Ui.note(this, "Full HUD editor: drag FIRE, ADS, RUN, SCOPE, RELOAD, GRENADE, MEDICAL, SWITCH, Pause and Settings anywhere on the landscape screen. Tap a button in the editor to change its size and opacity, or reset everything to the original layout."))
    ctl.addView(Ui.btn(this, "Open full HUD editor", true, true) { showHudEditor() }, Ui.lp(top = 8))
    fun toggle(label: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val b = Ui.btn(this, "$label: ${if (get()) "ON" else "OFF"}") {}
        b.setOnClickListener { set(!get()); b.text = "$label: ${if (get()) "ON" else "OFF"}" }
        ctl.addView(b, Ui.lp(top = 8))
    }
    toggle("Vibration", { prefs.vibration }, { prefs.vibration = it })
    toggle("Audio cues", { prefs.audio }, { prefs.audio = it })
    toggle("Larger menu text", { prefs.largeText }, { prefs.largeText = it })
    toggle("Diagnostics overlay in match", { prefs.showDiag }, { prefs.showDiag = it })
    c.addView(ctl, Ui.lp(top = 12))

    val misc = Ui.card(this)
    misc.addView(Ui.btn(this, "Share support report") { shareReport() })
    misc.addView(Ui.btn(this, "Clear match history") { prefs.clearHistory(); toast("History cleared") }, Ui.lp(top = 8))
    c.addView(misc, Ui.lp(top = 12))
    setScreen("settings", root)
}

fun MainActivity.shareReport() {
    val rep = Diag.report(this, "Profile: ${prefs.graphics} | recommended ${caps.recommended.id}")
    val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "CARE support report"); putExtra(Intent.EXTRA_TEXT, rep) }
    startActivity(Intent.createChooser(i, "Share support report"))
}


fun MainActivity.showLoadout() {
    val (root, c) = Ui.page(this, "Armory", "12 original CARE blasters • P-9 Spark sidearm always carried", prefs.largeText) { if (session != null) showLobby() else showMenu() }
    for (w in WeaponCatalog.all) {
        val sel = prefs.weapon == w.id
        val card = Ui.card(this)
        card.addView(Ui.tv(this, "${w.name}  •  ${w.rarity}" + if (sel) "  ✓ equipped" else "", 17f, if (sel) Ui.ACCENT else Ui.TEXT, true))
        card.addView(Ui.note(this, "${w.role} • ${w.fireMode}\nDamage ${w.damage} • Mag ${w.magazine} • Reload ${w.reloadMs / 1000.0}s • Range ${w.maxRange.toInt()}m • Optic ${w.opticZoom.toInt()}x"))
        // stat bars (presentation only; host uses the same catalog numbers)
        fun bar(label: String, frac: Float) = "$label ${"█".repeat((frac.coerceIn(0f,1f)*10).toInt())}${"░".repeat(10-(frac.coerceIn(0f,1f)*10).toInt())}"
        card.addView(Ui.note(this, bar("DMG", w.damage/100f) + "\n" + bar("RATE", (1200f/w.fireIntervalMs)/12f) + "\n" + bar("MAG ", w.magazine/46f), Ui.TEXT))
        card.addView(Ui.btn(this, if (sel) "Equipped" else "Equip", !sel, sel) { prefs.weapon = w.id; session?.sendLoadout(); showLoadout() }, Ui.lp(top = 6))
        c.addView(card, Ui.lp(top = 8))
    }
    c.addView(Ui.btn(this, "Open Gunsmith", true, true) { showGunsmith() }, Ui.lp(top = 12))
    setScreen("loadout", root)
}

fun MainActivity.showMarker(startId: Int) {
    var id = startId.coerceIn(0, 23)
    val (root, c) = Ui.page(this, "Player marker", "Marker ID = player number. DICT_4X4_50 ArUco code.", prefs.largeText) {
        window.attributes = window.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        if (session != null) showLobby() else showMenu()
    }
    window.attributes = window.attributes.also { it.screenBrightness = 1f }
    val img = ImageView(this).apply { setBackgroundColor(0xFFFFFFFF.toInt()); scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true }
    val label = Ui.tv(this, "", 18f, Ui.TEXT, true)
    fun load() {
        try { assets.open("markers/marker_%02d.png".format(id)).use { img.setImageBitmap(BitmapFactory.decodeStream(it)) } } catch (_: Exception) { toast("Marker image missing") }
        label.text = "Marker #$id" + if (id == session?.link?.myId) "  (YOU)" else ""
    }
    c.addView(label)
    c.addView(img, Ui.lp(Ui.MATCH, Ui.dp(340), 8))
    val r = Ui.row(this)
    r.addView(Ui.btn(this, "‹ Prev") { id = (id + 23) % 24; load() }, Ui.lp(0, Ui.WRAP, 0, 1f))
    r.addView(Ui.btn(this, "Next ›") { id = (id + 1) % 24; load() }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
    c.addView(r, Ui.lp(top = 8))
    c.addView(Ui.note(this, "Wear a printed copy on your chest and back, ${prefs.markerCm} cm wide (the match rule sets the size used for distance). Showing it on a phone screen works only at short range. Keep the white border. Players with unknown or duplicate marker IDs are never assigned to anyone."), Ui.lp(top = 8))
    load()
    setScreen("marker", root)
}

private class CheckRow(val name: String, val state: Int, val detail: String) // 0 ok, 1 warn, 2 fail

fun MainActivity.showDeviceCheck() {
    val (root, c) = Ui.page(this, "Device Check", "Camera • sensors • network • performance", prefs.largeText) { showMenu() }
    val rows = ArrayList<CheckRow>()
    rows.add(CheckRow("Phone", 0, "${caps.model}, Android API ${caps.sdk}, ${caps.cores} cores, ${caps.memClassMb} MB app memory class" + if (caps.lowRam) " (low-RAM device)" else ""))
    rows.add(CheckRow("Android version", if (caps.sdk >= 30) 0 else 2, if (caps.sdk >= 30) "Android 11 or newer" else "CARE targets Android 11+"))
    rows.add(CheckRow("Camera hardware", if (caps.hasCamera) 0 else 2, if (caps.hasCamera) "Present" else "No camera: gameplay impossible"))
    rows.add(CheckRow("Camera permission", if (hasCamera()) 0 else 2, if (hasCamera()) "Granted" else "Not granted - needed to play"))
    val vision = MarkerDetector()
    rows.add(CheckRow("Marker vision (OpenCV)", if (vision.available) 0 else 2, if (vision.available) "Native library loaded" else "Failed: ${vision.error}"))
    vision.release()
    val modelsOk = VisualPoseEngine.modelBundled(this)
    rows.add(CheckRow("Visual ID pose model (RTMO-m)", if (modelsOk) 0 else 1,
        if (modelsOk) "RTMO-m multi-person pose model is inside this APK (offline)." else "Not bundled in this build: Visual ID is unavailable; Marker Mode is unaffected. The model fetch step must succeed."))
    // B1: full Camera2 enumeration + which standard rear camera will be selected at 1.0x.
    try {
        val cams = CameraCaps.enumerate(this)
        val sel = CameraCaps.selectStandardRear(cams)
        rows.add(CheckRow("Rear camera selection (1.0x)", if (sel != null) 0 else 2,
            if (sel != null) "Selected camera ${sel.id}. " + sel.describe()
            else "No back camera found."))
        for (cam in cams) rows.add(CheckRow("Camera ${cam.id}", 0, cam.describe()))
    } catch (t: Throwable) {
        rows.add(CheckRow("Rear camera selection (1.0x)", 1, "Enumeration failed: ${t.message}"))
    }
    rows.add(CheckRow("Motion sensors", if (caps.hasRotationVector) 0 else 1, if (caps.hasRotationVector) "Rotation sensor available (gyro ${if (caps.hasGyro) "yes" else "no"}). Labels use it to stay on target briefly." else "No rotation sensor: labels will not be predicted when a marker is lost."))
    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps2 = cm.getNetworkCapabilities(cm.activeNetwork)
    val wifi = caps2?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    val ips = NetUtil.localIPv4()
    rows.add(CheckRow("Local network", if (ips.isNotEmpty()) 0 else 1,
        if (ips.isEmpty()) "No local IPv4 address. Join the same Wi-Fi as the other players, or turn on this phone's hotspot and have the others join it."
        else "Address ${ips.joinToString()}" + (if (wifi) " (Wi-Fi)" else " (not Wi-Fi: use Wi-Fi or hotspot)")))
    rows.add(CheckRow("Recommended profile", 0, "${caps.recommended.label}: ${caps.recommended.note}"))
    val temp = Diag.batteryTempC(this); val th = Diag.thermalLabel(Diag.thermalStatus(this))
    rows.add(CheckRow("Thermal / battery", if (th == "normal" || th == "light") 0 else 1, "Thermal $th, battery ${Diag.batteryPercent(this) ?: "?"}%, ${temp?.let { "%.1f".format(it) } ?: "?"} °C, free RAM ${Diag.freeMemMb(this)} MB"))
    for (r in rows) {
        val card = Ui.card(this)
        card.addView(Ui.tv(this, (when (r.state) { 0 -> "✔ "; 1 -> "▲ "; else -> "✖ " }) + r.name, 15f, when (r.state) { 0 -> Ui.ACCENT; 1 -> Ui.YELLOW; else -> Ui.RED }, true))
        card.addView(Ui.note(this, r.detail, Ui.TEXT))
        c.addView(card, Ui.lp(top = 8))
    }
    if (!hasCamera()) c.addView(Ui.btn(this, "Grant camera permission", true, true) { requestCameraOnly() }, Ui.lp(top = 12))
    c.addView(Ui.btn(this, "Run check again") { showDeviceCheck() }, Ui.lp(top = 8))
    c.addView(Ui.btn(this, "Share support report") { shareReport() }, Ui.lp(top = 8))
    setScreen("device", root)
}
