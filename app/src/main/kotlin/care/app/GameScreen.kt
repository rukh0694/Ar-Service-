package care.app

import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import androidx.camera.view.PreviewView
import care.core.*
import care.net.BaseLink
import care.net.ClientNode
import care.net.LinkStatus

/**
 * Milestone C match screen: screenshot-matched HUD layout over the live camera.
 *
 * Layout follows Ajmal's gameplay screenshot: pause top-left, settings top-right,
 * score/match/timer panels top-centre (drawn by ArOverlayView), roster right,
 * kill feed left, HP/ammo bottom-left, utility slots bottom-centre, large FIRE
 * button right, Run bottom-right. Removed screenshot elements stay removed.
 *
 * Honest scope: Fire/Reload/Switch/Pause/Settings work now. Run is a local
 * hold-to-sprint state that disables Fire/ADS (host-validated sprint is
 * Milestone G). ADS is a local aim state (genuine 3D ADS is Milestone F).
 * Scope/Grenade/Medical buttons are present in their final positions but
 * visibly marked as arriving in Milestones F/G; they do not fake an effect.
 */
class GameScreen(private val act: MainActivity, private val link: BaseLink) {
    private val prefs = act.prefs
    private val profile = Profile.fromId(prefs.graphics) ?: Profile.LOW
    private val handler = Handler(Looper.getMainLooper())
    val root = FrameLayout(act)
    private val preview = PreviewView(act).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    private val rt = GameRuntime(act, preview, link, prefs, profile)
    private val overlay = ArOverlayView(act, rt, prefs, profile)
    private val weaponView = WeaponView(act, profile, prefs.weaponSkin, AttachmentCatalog.slots.map { prefs.attachment(it) })
    private val controls = HashMap<String, Button>()
    private var running = false
    private var autoFire = false
    private var lastCtl = 0L
    private var ended = false
    private var sprinting = false
    private var adsHeld = false
    private var scopeOn = false
    private var lastDamageFlash = 0L
    private var safeLeft = 0
    private var safeTop = 0
    private var safeRight = 0
    private var safeBottom = 0

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(overlay, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(weaponView, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        // Preview/overlay/weapon fill the complete phone. Only touch controls
        // are kept inside cutout/system-bar safe areas.
        root.setOnApplyWindowInsetsListener { _, insets ->
            val cutout = insets.displayCutout
            safeLeft = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
            safeTop = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
            safeRight = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
            safeBottom = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
            applyHudLayout()
            insets
        }
        root.requestApplyInsets()
        buildControls()
        if (link.mirror.view?.settings?.idMode == IdMode.VISUAL) {
            val wd = Ui.btn(act, "Withdraw visual consent") { link.lobby("vconsent" to false); act.toast("Consent withdrawn: other phones delete your visual registration.") }
                .apply { minHeight = Ui.dp(36); minimumHeight = Ui.dp(36); textSize = 11f }
            root.addView(wd, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.START).also { it.topMargin = Ui.dp(112); it.leftMargin = Ui.dp(12) })
        }
    }

    private fun controlButton(key: String): Button {
        val spec = HudLayout.spec(key)
        return Button(act).apply {
            text = spec.label
            textSize = spec.textSp
            setTextColor(0xFFFFFFFF.toInt())
            isAllCaps = false
            background = Ui.glass(spec.background, if (spec.circular) 999 else 10, 0x88FFFFFF.toInt())
            elevation = Ui.dpf(7f)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(Ui.dp(2), 0, Ui.dp(2), 0)
            if (key == "swap") {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, 0, Ui.dp(8), 0)
            }
            controls[key] = this
        }
    }

    private fun placementFor(spec: HudControlSpec): HudPlacement {
        val cw = (root.width - safeLeft - safeRight).coerceAtLeast(1)
        val ch = (root.height - safeTop - safeBottom).coerceAtLeast(1)
        return (prefs.hudPlacement(spec.key) ?: HudLayout.defaultPlacement(spec, cw, ch)).sanitized()
    }

    /** Applies the saved HUD-editor layout (or original defaults) to every match button. */
    private fun applyHudLayout() {
        if (root.width <= 0 || root.height <= 0) return
        val cw = (root.width - safeLeft - safeRight).coerceAtLeast(1)
        val ch = (root.height - safeTop - safeBottom).coerceAtLeast(1)
        for (spec in HudLayout.specs) {
            val button = controls[spec.key] ?: continue
            val placement = placementFor(spec)
            val w = HudLayout.widthPx(spec, placement)
            val h = HudLayout.heightPx(spec, placement)
            val centerX = (placement.centerX * cw).coerceIn(w / 2f, maxOf(w / 2f, cw - w / 2f))
            val centerY = (placement.centerY * ch).coerceIn(h / 2f, maxOf(h / 2f, ch - h / 2f))
            val lp = button.layoutParams as? FrameLayout.LayoutParams ?: continue
            val left = safeLeft + kotlin.math.round(centerX - w / 2f).toInt()
            val top = safeTop + kotlin.math.round(centerY - h / 2f).toInt()
            if (lp.width != w || lp.height != h || lp.leftMargin != left || lp.topMargin != top ||
                lp.gravity != (Gravity.TOP or Gravity.START)
            ) {
                lp.width = w
                lp.height = h
                lp.gravity = Gravity.TOP or Gravity.START
                lp.leftMargin = left
                lp.topMargin = top
                lp.rightMargin = 0
                lp.bottomMargin = 0
                button.layoutParams = lp
            }
            button.textSize = spec.textSp * placement.scale
            if (spec.key == "pause" || spec.key == "settings") button.alpha = placement.opacity
        }
    }

    private fun addControl(button: Button) {
        val spec = HudLayout.spec(controls.entries.first { it.value === button }.key)
        root.addView(
            button,
            FrameLayout.LayoutParams(Ui.dp(spec.widthDp), Ui.dp(spec.heightDp), Gravity.TOP or Gravity.START)
        )
    }

    private fun buildControls() {
        // Pause (top-left) and Settings (top-right), as in the screenshot.
        addControl(controlButton("pause").apply { setOnClickListener { showPause() } })
        addControl(controlButton("settings").apply { setOnClickListener { showMatchSettings() } })

        // FIRE: large circular button, right side. Hold for auto-fire where the weapon allows it.
        addControl(controlButton("fire").apply {
            setOnTouchListener { _, e ->
                if (!isEnabled || sprinting) return@setOnTouchListener true
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { if (rt.fire()) weaponView.onFired() else weaponView.onDryFire(); startAutoFire() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> autoFire = false
                }
                true
            }
        })

        // Run: hold to sprint. Disables Fire/ADS while held.
        addControl(controlButton("run").apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (isEnabled) setSprinting(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setSprinting(false)
                }
                true
            }
        })

        // ADS: hold to aim down sights.
        addControl(controlButton("ads").apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (isEnabled && !sprinting) setAds(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setAds(false)
                }
                true
            }
        })

        // Scope: tap-toggle, optic weapons only. Live digital magnification of the camera scene.
        addControl(controlButton("scope").apply {
            setOnClickListener { setScope(!scopeOn) }
        })

        // Utility buttons are individually positionable in the HUD editor.
        addControl(controlButton("reload").apply { setOnClickListener { rt.reload() } })
        addControl(controlButton("grenade").apply {
            setOnClickListener {
                val ok = when (prefs.gearChoice) { "flash" -> rt.gear("flash"); "smoke" -> rt.gear("smoke"); else -> rt.grenade() }
                if (ok) weaponView.onGrenade()
            }
            setOnLongClickListener {
                prefs.gearChoice = when (prefs.gearChoice) { "grenade" -> "flash"; "flash" -> "smoke"; else -> "grenade" }
                act.toast("Gear: ${prefs.gearChoice.uppercase()} (long-press GEAR to change)"); refreshControls(); true
            }
        })
        addControl(controlButton("medical").apply {
            setOnClickListener { if (rt.medical()) weaponView.onMedical() }
        })

        // Weapon switch: tap switches, long-press inspects.
        addControl(controlButton("swap").apply {
            setOnClickListener { rt.switchWeapon() }
            setOnLongClickListener { weaponView.onInspect(); rt.inspectSound(); true }
        })

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyHudLayout() }
        root.post { applyHudLayout() }
    }

    private fun setSprinting(on: Boolean) {
        sprinting = on
        overlay.sprinting = on
        weaponView.setSprinting(on)
        rt.sprint(on)
        if (on) { autoFire = false; setAds(false); if (scopeOn) setScope(false) }
        refreshControls()
    }

    private fun setScope(on: Boolean) {
        val even = link.mirror.view?.settings?.evenFooting == true
        val opticZoom = if (even) rt.currentWeapon().opticZoom else maxOf(rt.currentWeapon().opticZoom, AttachmentCatalog.get(prefs.attachment("Optic")).zoom)
        if (on && opticZoom <= 1f) { act.toast("Fit a 2x/4x/6x optic in Armory for SCOPE zoom; AIM still works"); return }
        scopeOn = on
        val zoom = if (on) opticZoom else 1f
        preview.scaleX = zoom
        preview.scaleY = zoom
        overlay.scopeZoom = zoom
        weaponView.visibility = if (on) android.view.View.INVISIBLE else android.view.View.VISIBLE
        controls["scope"]?.text = if (on) "SCOPE\n${zoom.toInt()}x" else "SCOPE"
        if (on) setAds(false)
    }

    private fun setAds(on: Boolean) {
        if (adsHeld != on) rt.adsSound(on)
        adsHeld = on
        overlay.adsHeld = on
        weaponView.setAds(on)
    }

    private fun showPause() {
        val net = rt.netState().first
        AlertDialog.Builder(act).setTitle("Paused")
            .setMessage("The match continues for other players; pausing only opens this menu on your phone.\nNetwork: $net")
            .setPositiveButton("Resume", null)
            .setNeutralButton("Settings") { _, _ -> showMatchSettings() }
            .setNegativeButton("Leave match") { _, _ -> confirmExit() }
            .show()
    }

    private fun showMatchSettings() {
        val items = arrayOf(
            "Vibration: ${if (prefs.vibration) "ON" else "OFF"}",
            "Audio cues: ${if (prefs.audio) "ON" else "OFF"}",
            "Diagnostics overlay: ${if (prefs.showDiag) "ON" else "OFF"}"
        )
        AlertDialog.Builder(act).setTitle("Match settings")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> prefs.vibration = !prefs.vibration
                    1 -> prefs.audio = !prefs.audio
                    2 -> prefs.showDiag = !prefs.showDiag
                }
                showMatchSettings()
            }
            .setPositiveButton("Done", null)
            .show()
    }

    private fun startAutoFire() {
        val w = rt.currentWeapon()
        if (w.fireIntervalMs > 400) return
        autoFire = true
        handler.postDelayed(object : Runnable {
            override fun run() { if (autoFire && running && !sprinting) { if (rt.fire()) weaponView.onFired(); handler.postDelayed(this, w.fireIntervalMs + 10) } }
        }, w.fireIntervalMs + 10)
    }

    private fun setCtl(key: String, enabled: Boolean) {
        controls[key]?.let {
            it.isEnabled = enabled
            val customOpacity = prefs.hudPlacement(key)?.opacity ?: 1f
            it.alpha = customOpacity * if (enabled) 1f else 0.4f
        }
    }

    private fun refreshControls() {
        val v = rt.mirror.view ?: return
        val me = v.player(link.myId)
        val alive = me?.alive == true && v.phase == Phase.RUNNING
        setCtl("fire", alive && !sprinting)
        setCtl("ads", alive && !sprinting)
        setCtl("run", alive)
        setCtl("reload", alive)
        setCtl("swap", alive)
        setCtl("scope", alive)
        // Milestone G: live counts from host snapshot
        val gearCount = when (prefs.gearChoice) { "flash" -> me?.flashbangs ?: 0; "smoke" -> me?.smokes ?: 0; else -> me?.grenades ?: 0 }
        setCtl("grenade", alive && !sprinting && gearCount > 0)
        setCtl("medical", alive && !sprinting && (me?.medical ?: 0) > 0 && me?.healing != true)
        controls["grenade"]?.text = "${prefs.gearChoice.uppercase()}\n$gearCount"
        controls["medical"]?.text = if (me?.healing == true) "HEALING…" else "MEDICAL\n${me?.medical ?: 0}"
        controls["run"]?.text = if (sprinting) "RUN\n${me?.stamina ?: 0}" else "RUN"
        // Milestone E: keep the 3D weapon tied to real weapon state
        if (rt.damageFlashUntil != lastDamageFlash) {
            lastDamageFlash = rt.damageFlashUntil
            weaponView.onDamage()
        }
        weaponView.setWeapon(rt.currentWeapon().id)
        weaponView.setAmmoState(rt.mirror.weapon.ammo.getOrElse(rt.mirror.weapon.slot){0}, rt.currentWeapon().magazine)
        
        weaponView.setReloading(rt.mirror.weapon.reloadUntil, rt.currentWeapon().reloadMs)
        if (!alive && sprinting) setSprinting(false)
        if (!alive && adsHeld) setAds(false)
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            rt.uiTick()
            overlay.invalidate()
            val now = System.currentTimeMillis()
            if (now - lastCtl > 250) { lastCtl = now; refreshControls() }
            checkEnd()
            handler.postDelayed(this, if (profile == Profile.LOW) 45L else 33L)
        }
    }

    private fun checkEnd() {
        if (ended) return
        val v = rt.mirror.view
        val l = link
        val hostLost = l is ClientNode && (l.status == LinkStatus.HOST_LOST || l.status == LinkStatus.CLOSED && !rt.mirror.ended)
        if (rt.mirror.ended || v?.phase == Phase.ENDED || hostLost) {
            ended = true
            handler.postDelayed({ act.showResults(hostLost && !rt.mirror.ended) }, 1200)
        }
    }

    fun start() {
        running = true
        weaponView.onResume()
        act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        rt.start()
        handler.post(loop)
    }

    fun stop() {
        running = false
        weaponView.onPause()
        autoFire = false
        setSprinting(false)
        setAds(false)
        if (scopeOn) setScope(false)
        handler.removeCallbacksAndMessages(null)
        rt.stop()
        act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun confirmExit() {
        AlertDialog.Builder(act).setTitle("Leave match?")
            .setMessage("Overlays stop and the camera is released." + if (link.isHost) "\nYou are the host: leaving ends the match for everyone." else "")
            .setPositiveButton("Leave") { _, _ -> act.leaveMatch() }
            .setNegativeButton("Stay", null).show()
    }
}
