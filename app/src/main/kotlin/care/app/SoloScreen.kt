package care.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import care.core.*
import kotlin.math.*

/** Milestone Q Solo setup (portrait) + skybot-wave AR match (landscape, complete screen 1x). Original CARE skybots/presentation. */
fun MainActivity.showSoloSetup() {
    val (root, c) = Ui.page(this, "Solo", "Skybot waves in your room • 1 player • offline", prefs.largeText) { showPlay() }
    val card = Ui.card(this)
    card.addView(Ui.tv(this, "SOLO — Skybot Waves", 20f, Ui.ACCENT, true))
    card.addView(Ui.note(this, "Turn your body and phone to aim. Skybots fly around your real room through the camera. Boss every 5 waves, 10 waves to victory. Use AIM, FIRE, SCOPE, GEAR and MEDICAL. Powerups drop from skybots: Patch, Shield, Rapid, Overcharge.", Ui.TEXT))
    card.addView(Ui.note(this, "Equipped: ${WeaponCatalog.get(prefs.weapon).name} • ${AttachmentCatalog.get(prefs.attachment("Optic")).name} • Gear: ${prefs.gearChoice.uppercase()}", Ui.ACCENT))
    c.addView(card, Ui.lp(top = 8))
    val safe = Ui.card(this)
    safe.addView(Ui.tv(this, "Safety", 16f, Ui.YELLOW, true))
    safe.addView(Ui.note(this, "Play only in a private, clear, well-lit space. Stay in one spot and turn to aim; do not walk/run/jump. Never point the phone at people who are not playing. Solo uses on-device person detection (no facial recognition): if a person is detected, firing pauses and a warning shows. Stop if anyone enters the play space.", Ui.TEXT))
    c.addView(safe, Ui.lp(top = 10))
    for (d in SoloDifficulty.values()) {
        c.addView(Ui.btn(this, "▶ START SOLO — ${d.label}", true, d == SoloDifficulty.NORMAL) { startSolo(d) }, Ui.lp(top = 10))
    }
    c.addView(Ui.btn(this, "Armory (change blaster)") { showLoadout() }, Ui.lp(top = 10))
    c.addView(Ui.btn(this, "Gunsmith (optic/attachments)") { showGunsmith() }, Ui.lp(top = 8))
    c.addView(Ui.btn(this, "Gear selection") { showGear() }, Ui.lp(top = 8))
    setScreen("solo_setup", root)
}

class SoloScreen(private val act: MainActivity, difficulty: SoloDifficulty) {
    private val prefs = act.prefs
    private val profile = Profile.fromId(prefs.graphics) ?: Profile.MAXIMUM
    private val handler = Handler(Looper.getMainLooper())
    val root = FrameLayout(act)
    private val preview = PreviewView(act).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    val engine = SoloEngine(difficulty)
    private val orientation = OrientationProvider(act)
    private val overlay = SoloOverlayView(act, this)
    private val weaponView = WeaponView(act, profile, prefs.weaponSkin, AttachmentCatalog.slots.map { prefs.attachment(it) })
    private val controls = HashMap<String, Button>()
    private var camera: CameraController? = null
    private var audio: WeaponAudio? = null
    private var poseEngine: VisualPoseEngine? = null
    private var converter: FrameConverter? = null
    @Volatile var personDetected = false; private set
    @Volatile var personCheckNote = "person check starting"
    private var lastPersonCheck = 0L
    private var lastHeading = 0.0
    private var running = false
    private var paused = false
    private var ended = false
    private var slot = 0
    private val ammo = intArrayOf(weapon().magazine, WeaponCatalog.get(WeaponCatalog.SIDEARM_ID).magazine)
    private var reloadUntil = 0L
    private var nextFireAt = 0L
    private var autoFire = false
    private var sprinting = false
    private var adsHeld = false
    private var scopeOn = false
    private var scopeZoom = 1f
    var grenades = PlayerRules.START_GRENADES; private set
    var flashbangs = PlayerRules.START_FLASH; private set
    var smokes = PlayerRules.START_SMOKE; private set
    var medical = PlayerRules.START_MEDICAL; private set
    var hitFlashUntil = 0L; var damageFlashUntil = 0L; var fireFlashUntil = 0L
    var flashUntil = 0L; var smokeUntil = 0L; var gearThrownAt = 0L; var gearKind = ""
    var banner = ""; var bannerUntil = 0L
    val damageNumbers = ArrayList<Triple<Float, Float, Pair<Int, Long>>>() // xFrac,yFrac,(dmg,at)
    private var safeLeft = 0; private var safeTop = 0; private var safeRight = 0; private var safeBottom = 0
    private var lastEventSeen = 0

    fun weapon(): WeaponDef = WeaponCatalog.get(if (slot == 0) prefs.weapon else WeaponCatalog.SIDEARM_ID)
    fun ammoNow() = ammo[slot]
    fun reloading(now: Long) = now < reloadUntil
    fun heading() = orientation.current?.headingDeg() ?: 0.0
    fun elevation() = orientation.current?.elevationDeg() ?: 0.0
    fun orientation() = orientation.current

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(overlay, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(weaponView, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val cutout = insets.displayCutout
            safeLeft = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
            safeTop = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
            safeRight = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
            safeBottom = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
            applyHudLayout(); insets
        }
        root.requestApplyInsets()
        buildControls()
    }

    private fun controlButton(key: String): Button {
        val spec = HudLayout.spec(key)
        return Button(act).apply {
            text = spec.label; textSize = spec.textSp; setTextColor(0xFFFFFFFF.toInt()); isAllCaps = false
            background = Ui.glass(spec.background, if (spec.circular) 999 else 10, 0x88FFFFFF.toInt())
            elevation = Ui.dpf(7f); minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(Ui.dp(2), 0, Ui.dp(2), 0); controls[key] = this
        }
    }
    private fun addControl(b: Button) {
        val spec = HudLayout.spec(controls.entries.first { it.value === b }.key)
        root.addView(b, FrameLayout.LayoutParams(Ui.dp(spec.widthDp), Ui.dp(spec.heightDp), Gravity.TOP or Gravity.START))
    }
    private fun applyHudLayout() {
        if (root.width <= 0 || root.height <= 0) return
        val cw = (root.width - safeLeft - safeRight).coerceAtLeast(1)
        val ch = (root.height - safeTop - safeBottom).coerceAtLeast(1)
        for (spec in HudLayout.specs) {
            val button = controls[spec.key] ?: continue
            val placement = (prefs.hudPlacement(spec.key) ?: HudLayout.defaultPlacement(spec, cw, ch)).sanitized()
            val w = HudLayout.widthPx(spec, placement); val h = HudLayout.heightPx(spec, placement)
            val cx = (placement.centerX * cw).coerceIn(w / 2f, maxOf(w / 2f, cw - w / 2f))
            val cy = (placement.centerY * ch).coerceIn(h / 2f, maxOf(h / 2f, ch - h / 2f))
            val lp = button.layoutParams as? FrameLayout.LayoutParams ?: continue
            lp.width = w; lp.height = h; lp.gravity = Gravity.TOP or Gravity.START
            lp.leftMargin = safeLeft + round(cx - w / 2f).toInt(); lp.topMargin = safeTop + round(cy - h / 2f).toInt()
            lp.rightMargin = 0; lp.bottomMargin = 0; button.layoutParams = lp
            button.textSize = spec.textSp * placement.scale
        }
    }
    private fun buildControls() {
        addControl(controlButton("pause").apply { setOnClickListener { showPause() } })
        addControl(controlButton("settings").apply { setOnClickListener { showPause() } })
        addControl(controlButton("fire").apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { fire(); startAutoFire() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> autoFire = false
                }; true
            }
        })
        addControl(controlButton("run").apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> setSprinting(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setSprinting(false)
                }; true
            }
        })
        addControl(controlButton("ads").apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (!sprinting) setAds(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setAds(false)
                }; true
            }
        })
        addControl(controlButton("scope").apply { setOnClickListener { setScope(!scopeOn) } })
        addControl(controlButton("reload").apply { setOnClickListener { reload() } })
        addControl(controlButton("grenade").apply {
            setOnClickListener { throwGear() }
            setOnLongClickListener {
                prefs.gearChoice = when (prefs.gearChoice) { "grenade" -> "flash"; "flash" -> "smoke"; else -> "grenade" }
                banner("Gear: ${prefs.gearChoice.uppercase()}"); refreshControls(); true
            }
        })
        addControl(controlButton("medical").apply { setOnClickListener { useMedical() } })
        addControl(controlButton("swap").apply {
            setOnClickListener { slot = 1 - slot; audio?.switchWeapon(weapon().family); weaponView.setWeapon(weapon().id); refreshControls() }
            setOnLongClickListener { weaponView.onInspect(); audio?.inspect(weapon().family); true }
        })
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyHudLayout() }
        root.post { applyHudLayout() }
    }
    private fun banner(s: String) { banner = s; bannerUntil = SystemClock.elapsedRealtime() + 2200 }
    private fun setSprinting(on: Boolean) { sprinting = on; weaponView.setSprinting(on); if (on) { autoFire = false; setAds(false); if (scopeOn) setScope(false) } }
    private fun setAds(on: Boolean) { if (adsHeld != on) audio?.ads(on); adsHeld = on; overlay.adsHeld = on; weaponView.setAds(on) }
    private fun setScope(on: Boolean) {
        val zoom = max(weapon().opticZoom, AttachmentCatalog.get(prefs.attachment("Optic")).zoom)
        if (on && zoom <= 1f) { banner("Fit a 2x/4x/6x optic in Gunsmith for SCOPE"); return }
        scopeOn = on; scopeZoom = if (on) zoom else 1f
        preview.scaleX = scopeZoom; preview.scaleY = scopeZoom; overlay.scopeZoom = scopeZoom
        weaponView.visibility = if (on) View.INVISIBLE else View.VISIBLE
        controls["scope"]?.text = if (on) "SCOPE\n${scopeZoom.toInt()}x" else "SCOPE"
        if (on) setAds(false)
    }
    fun fire(): Boolean {
        val now = System.currentTimeMillis()
        if (!running || paused || sprinting || engine.phase != SoloPhase.RUNNING) return false
        if (personDetected) { banner("PERSON DETECTED — firing paused"); return false }
        if (now < reloadUntil) return false
        if (ammo[slot] <= 0) { audio?.empty(); reload(); return false }
        if (now < nextFireAt) return false
        val w = weapon(); ammo[slot]--
        val interval = if (now < engine.rapidUntil) (w.fireIntervalMs * 0.55).toLong() else w.fireIntervalMs
        nextFireAt = now + interval
        fireFlashUntil = SystemClock.elapsedRealtime() + 90
        audio?.fire(w.family); weaponView.onFired()
        val hit = engine.shoot(now, heading(), elevation(), w, scopeZoom)
        if (hit != null) {
            hitFlashUntil = SystemClock.elapsedRealtime() + 250; audio?.hit()
            val p = overlay.project(hit.skybot)
            if (p != null) damageNumbers += Triple(p.first, p.second, hit.damage to SystemClock.elapsedRealtime())
            if (hit.killed) { audio?.elim(); banner("${hit.skybot.kind.label} down" + (hit.powerup?.let { " • ${it.label}" } ?: "")) }
        }
        if (ammo[slot] <= 0) reload() // auto-reload on empty, like the reference system
        refreshControls(); return true
    }
    private fun startAutoFire() {
        if (weapon().fireIntervalMs > 400) return
        autoFire = true
        handler.postDelayed(object : Runnable {
            override fun run() { if (autoFire && running && !paused) { fire(); handler.postDelayed(this, weapon().fireIntervalMs + 10) } }
        }, weapon().fireIntervalMs + 10)
    }
    fun reload(): Boolean {
        val now = System.currentTimeMillis(); val w = weapon()
        if (ammo[slot] >= w.magazine || now < reloadUntil) return false
        reloadUntil = now + w.reloadMs; audio?.reload(w.family)
        weaponView.setReloading(reloadUntil, w.reloadMs); refreshControls(); return true
    }
    private fun throwGear() {
        if (paused || personDetected || engine.phase != SoloPhase.RUNNING) { if (personDetected) banner("PERSON DETECTED — gear paused"); return }
        val kind = prefs.gearChoice
        val ok = when (kind) { "flash" -> flashbangs > 0; "smoke" -> smokes > 0; else -> grenades > 0 }
        if (!ok) { audio?.empty(); banner("No ${kind} left"); return }
        when (kind) { "flash" -> flashbangs--; "smoke" -> smokes--; else -> grenades-- }
        val affected = engine.gear(System.currentTimeMillis(), kind, heading(), elevation())
        gearThrownAt = SystemClock.elapsedRealtime(); gearKind = kind; weaponView.onGrenade(); audio?.grenadeThrow()
        handler.postDelayed({
            audio?.grenadeBoom()
            if (kind == "flash") flashUntil = SystemClock.elapsedRealtime() + PlayerRules.FLASH_WHITEOUT_MS
            if (kind == "smoke") smokeUntil = SystemClock.elapsedRealtime() + PlayerRules.SMOKE_CLOUD_MS
            banner("${kind.uppercase()} • $affected skybot(s) affected")
        }, 900)
        refreshControls()
    }
    private fun useMedical() {
        if (medical <= 0 || engine.hp >= 500) { banner(if (medical <= 0) "No medical kits" else "HP full"); return }
        medical--; engine.heal(50); weaponView.onMedical(); audio?.heal(); banner("Patched +50 HP"); refreshControls()
    }
    private fun showPause() {
        paused = true; autoFire = false
        AlertDialog.Builder(act).setTitle("Solo paused")
            .setMessage("Wave ${engine.wave} • Score ${engine.score} • HP ${engine.hp}\n$personCheckNote")
            .setPositiveButton("Resume") { _, _ -> paused = false }
            .setNeutralButton("Restart") { _, _ -> act.startSolo(engine.difficulty) }
            .setNegativeButton("Leave Solo") { _, _ -> act.leaveSolo() }
            .setOnCancelListener { paused = false }
            .show()
    }
    fun confirmExit() {
        paused = true
        AlertDialog.Builder(act).setTitle("Leave Solo?")
            .setPositiveButton("Leave") { _, _ -> act.leaveSolo() }
            .setNegativeButton("Stay") { _, _ -> paused = false }.show()
    }
    private fun refreshControls() {
        val alive = engine.phase == SoloPhase.RUNNING && !paused && !personDetected
        fun set(key: String, en: Boolean) { controls[key]?.let { it.isEnabled = en; it.alpha = if (en) 1f else 0.45f } }
        set("fire", alive && !sprinting); set("ads", alive && !sprinting); set("scope", alive)
        set("reload", alive); set("swap", alive); set("run", alive); set("medical", alive && medical > 0)
        val gc = when (prefs.gearChoice) { "flash" -> flashbangs; "smoke" -> smokes; else -> grenades }
        set("grenade", alive && gc > 0)
        controls["grenade"]?.text = "${prefs.gearChoice.uppercase()}\n$gc"
        controls["medical"]?.text = "MEDICAL\n$medical"
        weaponView.setWeapon(weapon().id)
        weaponView.setAmmoState(ammo[slot], weapon().magazine)
    }
    private fun onImage(img: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPersonCheck < 700) return
        lastPersonCheck = now
        val eng = poseEngine; val conv = converter
        if (eng == null || conv == null || !eng.available) {
            personCheckNote = "person check unavailable (model not in build) — keep space clear"
            return
        }
        try {
            val bgr = conv.toUprightBgr(img, img.imageInfo.rotationDegrees)
            val persons = eng.detect(bgr)
            personDetected = persons.isNotEmpty()
            engine.personBlock = personDetected
            personCheckNote = if (personDetected) "PERSON DETECTED — firing paused" else "person check clear"
            if (personDetected) banner("PERSON DETECTED — firing paused")
        } catch (t: Throwable) { personCheckNote = "person check error: ${t.message}" }
    }
    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.currentTimeMillis()
            if (!paused) {
                if (reloadUntil in 1..now) { ammo[slot] = weapon().magazine; reloadUntil = 0; refreshControls() }
                val h = heading(); var dh = h - lastHeading; if (dh > 180) dh -= 360; if (dh < -180) dh += 360
                weaponView.setTurnVelocity((dh * 30.0).toFloat()); lastHeading = h
                val dmg = engine.tick(now, h)
                if (dmg > 0) { damageFlashUntil = SystemClock.elapsedRealtime() + 300; weaponView.onDamage() }
                while (lastEventSeen < engine.events.size) {
                    val e = engine.events[lastEventSeen++]
                    if (e.kind == "wave" || e.kind == "clear" || e.kind == "power") banner(e.text)
                }
                if ((engine.phase == SoloPhase.GAME_OVER || engine.phase == SoloPhase.VICTORY) && !ended) {
                    ended = true
                    handler.postDelayed({ act.showSoloResults(this@SoloScreen) }, 1400)
                }
            }
            overlay.invalidate(); refreshControls()
            handler.postDelayed(this, 33)
        }
    }
    fun start() {
        running = true; paused = false
        try { if (audio == null) audio = WeaponAudio(act, prefs) } catch (t: Throwable) { Diag.log("solo", "audio init failed: ${t.message}"); audio = null }
        orientation.screenRotationDeg = when (act.display?.rotation) { android.view.Surface.ROTATION_90 -> 90; android.view.Surface.ROTATION_270 -> 270; else -> 90 }
        try { orientation.start() } catch (t: Throwable) { Diag.log("solo", "orientation start failed: ${t.message}") }
        try { poseEngine = act.visualService.acquireEngine() } catch (t: Throwable) { Diag.log("solo", "pose engine failed: ${t.message}"); poseEngine = null }
        converter = FrameConverter()
        if (poseEngine?.available != true) personCheckNote = "person check unavailable — keep space clear"
        try {
            camera = CameraController(act, act, preview, profile, onImage = ::onImage,
                onError = { banner("Camera error: $it") }, fullScreenLandscape = true).also { it.start() }
        } catch (t: Throwable) { Diag.log("solo", "camera start failed: ${t.message}"); banner("Camera could not start — check permission and retry") }
        engine.start(System.currentTimeMillis(), heading())
        act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.post(loop); refreshControls()
    }
    fun stop() {
        running = false; autoFire = false
        handler.removeCallbacksAndMessages(null)
        camera?.stop(); camera = null; orientation.stop()
        if (poseEngine != null) { poseEngine = null; act.visualService.releaseEngine() }
        converter?.release(); converter = null
        audio?.release(); audio = null
        weaponView.onPause()
        act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    fun resumeView() { weaponView.onResume() }
}

class SoloOverlayView(ctx: Context, private val s: SoloScreen) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    @Volatile var adsHeld = false
    @Volatile var scopeZoom = 1f

    /** Project skybot direction to screen fractions, or null if behind/outside. FOV approx from complete-screen camera. */
    fun project(skybot: Skybot): Pair<Float, Float>? {
        val o = s.orientation() ?: return null
        val world = Orientation.fromHeadingElevation(skybot.heading, skybot.elevation)
        val p = o.project(world) ?: return null
        val tanH = tan(Math.toRadians(38.0)) / scopeZoom // ~76° horizontal half-angle budget
        val tanV = tan(Math.toRadians(24.0)) / scopeZoom
        val x = 0.5 + p.first / (2 * tanH); val y = 0.5 - p.second / (2 * tanV)
        if (x < -0.25 || x > 1.25 || y < -0.25 || y > 1.25) return null
        return x.toFloat() to y.toFloat()
    }
    private fun label(c: Canvas, str: String, x: Float, y: Float, color: Int, size: Float = 14f, center: Boolean = false) {
        text.textSize = size * d; text.color = color; text.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        val w = text.measureText(str); val left = if (center) x - w / 2 else x
        fill.color = 0x990A1420.toInt(); c.drawRoundRect(RectF(left - 6 * d, y - size * d - 4 * d, left + w + 6 * d, y + 6 * d), 8 * d, 8 * d, fill)
        c.drawText(str, x, y, text)
    }
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); val now = SystemClock.elapsedRealtime()
        val e = s.engine
        // skybots far-to-near
        for (skybot in e.skybots.filter { it.alive }.sortedByDescending { it.distM }) {
            val p = project(skybot) ?: continue
            drawSkybot(c, skybot, p.first * W, p.second * H, now)
        }
        // tracers
        if (now < s.fireFlashUntil + 120) {
            stroke.color = 0xFF7CFCFF.toInt(); stroke.strokeWidth = 3f * d
            c.drawLine(W * 0.62f, H * 0.78f, W / 2, H / 2, stroke)
        }
        // crosshair / hit marker
        val hit = now < s.hitFlashUntil
        stroke.color = if (hit) 0xFFFF4040.toInt() else 0xEEFFFFFF.toInt(); stroke.strokeWidth = 2.5f * d
        val g = (if (adsHeld) 5f else 9f) * d; val l = (if (adsHeld) 15f else 22f) * d
        c.drawLine(W / 2 - g - l, H / 2, W / 2 - g, H / 2, stroke); c.drawLine(W / 2 + g, H / 2, W / 2 + g + l, H / 2, stroke)
        c.drawLine(W / 2, H / 2 - g - l, W / 2, H / 2 - g, stroke); c.drawLine(W / 2, H / 2 + g, W / 2, H / 2 + g + l, stroke)
        if (hit) for ((dx, dy) in listOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1))
            c.drawLine(W / 2 + dx * 10 * d, H / 2 + dy * 10 * d, W / 2 + dx * 20 * d, H / 2 + dy * 20 * d, stroke)
        // damage numbers
        s.damageNumbers.removeAll { now - it.third.second > 900 }
        for ((fx, fy, pair) in s.damageNumbers) {
            val age = (now - pair.second) / 900f
            label(c, "-${pair.first}", fx * W, fy * H - age * 46 * d, 0xFFFFD54F.toInt(), 16f, true)
        }
        // gear throw arc + smoke/flash
        val thrown = now - s.gearThrownAt
        if (thrown in 0..900) {
            val (fx, fy, fs) = ThrowArc.point(thrown / 900f)
            fill.color = 0xFF222222.toInt()
            c.drawCircle(W * (0.62f - 0.12f * fx), H * (0.78f - 0.48f * fy), 13 * d * fs, fill)
        }
        if (now < s.smokeUntil) {
            fill.color = 0x664FC3F7
            for (i in 0 until 26) {
                val seed = (i * 73 % 100) / 100f; val seed2 = (i * 37 % 100) / 100f
                c.drawCircle(W * (0.25f + 0.5f * seed), H * (0.3f + 0.45f * seed2), (34 + i % 5 * 12) * d, fill)
            }
        }
        if (now < s.flashUntil) { fill.color = 0xE6FFFFFF.toInt(); c.drawRect(0f, 0f, W, H, fill) }
        if (now < s.damageFlashUntil) {
            fill.color = 0x55FF2020; c.drawRect(0f, 0f, W, 26 * d, fill); c.drawRect(0f, H - 26 * d, W, H, fill)
            c.drawRect(0f, 0f, 26 * d, H, fill); c.drawRect(W - 26 * d, 0f, W, H, fill)
        }
        // top HUD
        val remain = e.skybots.count { it.alive } + e.remainingToSpawn()
        label(c, "SOLO  WAVE ${max(1, e.wave)}/${e.totalWaves}  •  skybots $remain  •  score ${e.score}", W / 2, 34 * d, Ui.ACCENT, 16f, true)
        label(c, "HP ${e.hp}/500" + (if (e.shield > 0) "  SHIELD ${e.shield}" else "") + "  •  ${s.weapon().name}  ${s.ammoNow()}/${s.weapon().magazine}" + (if (s.reloading(System.currentTimeMillis())) "  RELOADING" else ""), 16 * d, H - 118 * d, if (e.hp < 150) Ui.RED else Ui.TEXT, 15f)
        val power = when {
            System.currentTimeMillis() < e.overchargeUntil -> "OVERCHARGE x2"
            System.currentTimeMillis() < e.rapidUntil -> "RAPID FIRE"
            else -> ""
        }
        if (power.isNotEmpty()) label(c, power, W / 2, 62 * d, 0xFFFFD54F.toInt(), 14f, true)
        if (e.phase == SoloPhase.COUNTDOWN) label(c, "GET READY — turn to aim", W / 2, H / 2 - 70 * d, Ui.ACCENT, 22f, true)
        if (e.phase == SoloPhase.WAVE_CLEAR) label(c, "WAVE ${e.wave} CLEAR", W / 2, H / 2 - 70 * d, Ui.ACCENT, 24f, true)
        if (s.personDetected) label(c, "⚠ PERSON DETECTED — FIRING PAUSED", W / 2, H * 0.22f, Ui.RED, 20f, true)
        if (now < s.bannerUntil && s.banner.isNotEmpty()) label(c, s.banner, W / 2, H * 0.8f, Ui.TEXT, 16f, true)
        // off-screen direction arrows
        for (skybot in e.skybots.filter { it.alive }) {
            if (project(skybot) != null) continue
            var dh = Orientation.normDeg(skybot.heading - s.heading() + 180) - 180
            val x = if (dh > 0) W - 34 * d else 34 * d
            label(c, if (dh > 0) "▶" else "◀", x, H / 2, if (skybot.boss) Ui.RED else Ui.YELLOW, 22f, true)
        }
        if (scopeZoom > 1f) drawScope(c, W, H)
    }
    private fun drawScope(c: Canvas, W: Float, H: Float) {
        val r = min(W, H) * 0.46f
        fill.color = 0xE6000000.toInt()
        val path = Path().apply { addRect(0f, 0f, W, H, Path.Direction.CW); addCircle(W / 2, H / 2, r, Path.Direction.CCW) }
        c.drawPath(path, fill)
        stroke.color = 0xAAFFFFFF.toInt(); c.drawCircle(W / 2, H / 2, r, stroke)
        label(c, "${scopeZoom.toInt()}x", W / 2, H / 2 + r - 14 * d, Ui.TEXT, 14f, true)
    }
    /** Original 3D-look skybot: shaded body, arms, spinning rotors, glowing eye, legs, health bar. */
    private fun drawSkybot(c: Canvas, skybot: Skybot, cx: Float, cy: Float, now: Long) {
        val scale = (150f / skybot.distM.toFloat()).coerceIn(0.45f, 2.6f) * d * scopeZoom
        val bodyW = 54f * scale * if (skybot.boss) 1.7f else 1f
        val bodyH = 30f * scale * if (skybot.boss) 1.7f else 1f
        val bob = sin(now / 240.0 + skybot.id).toFloat() * 4f * scale
        val y = cy + bob
        val flash = now < skybot.flashUntil
        val base = when (skybot.kind) {
            SkybotKind.SCOUT -> 0xFF37C8D9.toInt(); SkybotKind.WEAVER -> 0xFF9C6BFF.toInt()
            SkybotKind.STRIKER -> 0xFFFF8A3D.toInt(); SkybotKind.BULWARK -> 0xFF8D9BA8.toInt()
            SkybotKind.BOSS -> 0xFFFF3D5A.toInt()
        }
        // shadow/glow
        fill.color = 0x33000000; c.drawOval(RectF(cx - bodyW * 0.7f, y + bodyH * 1.15f, cx + bodyW * 0.7f, y + bodyH * 1.45f), fill)
        // arms + rotors
        stroke.color = 0xFF1B2632.toInt(); stroke.strokeWidth = 5f * scale
        for ((sx, sy) in listOf(-1f to -0.55f, 1f to -0.55f, -1f to 0.45f, 1f to 0.45f)) {
            val rx = cx + sx * bodyW * 0.95f; val ry = y + sy * bodyH
            c.drawLine(cx, y, rx, ry, stroke)
            val spin = sin(now / 28.0 + skybot.id + sx).toFloat()
            stroke.color = 0xCCFFFFFF.toInt(); stroke.strokeWidth = 3f * scale
            c.drawLine(rx - 24f * scale * abs(spin), ry, rx + 24f * scale * abs(spin), ry, stroke)
            fill.color = 0xFF263645.toInt(); c.drawCircle(rx, ry, 6f * scale, fill)
            stroke.color = 0xFF1B2632.toInt(); stroke.strokeWidth = 5f * scale
        }
        // body (layered shading = 3D look)
        fill.color = if (flash) 0xFFFFFFFF.toInt() else base
        c.drawRoundRect(RectF(cx - bodyW / 2, y - bodyH / 2, cx + bodyW / 2, y + bodyH / 2), 12f * scale, 12f * scale, fill)
        fill.color = 0x55FFFFFF
        c.drawRoundRect(RectF(cx - bodyW / 2, y - bodyH / 2, cx + bodyW / 2, y - bodyH * 0.08f), 12f * scale, 12f * scale, fill)
        fill.color = 0x44000000
        c.drawRoundRect(RectF(cx - bodyW / 2, y + bodyH * 0.18f, cx + bodyW / 2, y + bodyH / 2), 12f * scale, 12f * scale, fill)
        // eye / core
        fill.color = if (flash) 0xFFFF2020.toInt() else 0xFFFFE082.toInt()
        c.drawCircle(cx, y, 9f * scale * if (skybot.boss) 1.5f else 1f, fill)
        fill.color = 0xFF201408.toInt(); c.drawCircle(cx, y, 4f * scale, fill)
        // legs
        stroke.color = 0xFF1B2632.toInt(); stroke.strokeWidth = 4f * scale
        c.drawLine(cx - bodyW * 0.28f, y + bodyH / 2, cx - bodyW * 0.4f, y + bodyH * 0.95f, stroke)
        c.drawLine(cx + bodyW * 0.28f, y + bodyH / 2, cx + bodyW * 0.4f, y + bodyH * 0.95f, stroke)
        // bracket + name + HP
        stroke.color = if (skybot.boss) Ui.RED else Ui.YELLOW; stroke.strokeWidth = 2.5f * d
        val half = bodyW * 0.85f; val arm = 16f * scale
        for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) {
            c.drawLine(cx + sx * half, cy + sy * half * 0.72f, cx + sx * (half - arm), cy + sy * half * 0.72f, stroke)
            c.drawLine(cx + sx * half, cy + sy * half * 0.72f, cx + sx * half, cy + sy * (half * 0.72f - arm), stroke)
        }
        label(c, "${skybot.kind.label}  ${"%.0f".format(skybot.distM)}m", cx, cy - half * 0.72f - 10 * d, Ui.TEXT, 12f, true)
        val bw = bodyW * 1.3f
        fill.color = 0xAA000000.toInt(); c.drawRoundRect(RectF(cx - bw / 2, cy + half * 0.72f + 6 * d, cx + bw / 2, cy + half * 0.72f + 14 * d), 4 * d, 4 * d, fill)
        fill.color = if (skybot.hp > skybot.maxHp / 3) Ui.ACCENT else Ui.RED
        c.drawRoundRect(RectF(cx - bw / 2, cy + half * 0.72f + 6 * d, cx - bw / 2 + bw * skybot.hp / skybot.maxHp, cy + half * 0.72f + 14 * d), 4 * d, 4 * d, fill)
    }
}
