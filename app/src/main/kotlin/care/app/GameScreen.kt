package care.app

import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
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
    private val preview = PreviewView(act).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    private val rt = GameRuntime(act, preview, link, prefs, profile)
    private val overlay = ArOverlayView(act, rt, prefs, profile)
    private val weaponView = WeaponView(act, profile, prefs.weaponSkin)
    private val controls = HashMap<String, Button>()
    private var running = false
    private var autoFire = false
    private var lastCtl = 0L
    private var ended = false
    private var sprinting = false
    private var adsHeld = false
    private var scopeOn = false
    private var lastDamageFlash = 0L

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(overlay, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(weaponView, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        buildControls()
        if (Features.FACE_UI && link.mirror.view?.settings?.idMode == IdMode.FACE) {
            val wd = Ui.btn(act, "Withdraw face consent") { link.lobby("fconsent" to false); act.toast("Consent withdrawn: other phones delete your face template.") }
                .apply { minHeight = Ui.dp(36); minimumHeight = Ui.dp(36); textSize = 11f }
            root.addView(wd, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.START).also { it.topMargin = Ui.dp(112); it.leftMargin = Ui.dp(12) })
        }
    }

    private fun circle(key: String, label: String, sizeDp: Int, bg: Int, textSp: Float = 13f): Button =
        Button(act).apply {
            text = label; textSize = textSp; setTextColor(0xFFFFFFFF.toInt()); isAllCaps = false
            background = Ui.glass(bg, sizeDp / 2, 0x88FFFFFF.toInt())
            elevation = Ui.dpf(7f)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(0, 0, 0, 0)
            controls[key] = this
        }

    private fun add(view: Button, sizeDp: Int, gravity: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) {
        root.addView(view, FrameLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp), gravity).also {
            it.leftMargin = Ui.dp(l); it.topMargin = Ui.dp(t); it.rightMargin = Ui.dp(r); it.bottomMargin = Ui.dp(b)
        })
    }

    private fun buildControls() {
        val dark = 0xCC101820.toInt()
        // Pause (top-left) and Settings (top-right), as in the screenshot.
        val pause = circle("pause", "❚❚", 52, dark, 16f).apply { setOnClickListener { showPause() } }
        add(pause, 52, Gravity.TOP or Gravity.START, l = 12, t = 12)
        val settings = circle("settings", "⚙", 52, dark, 22f).apply { setOnClickListener { showMatchSettings() } }
        add(settings, 52, Gravity.TOP or Gravity.END, r = 12, t = 12)

        // FIRE: large circular button, right side.
        val fire = circle("fire", "FIRE", 104, 0xCCB02020.toInt(), 18f).apply {
            setOnTouchListener { _, e ->
                if (!isEnabled || sprinting) return@setOnTouchListener true
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { if (rt.fire()) weaponView.onFired() else weaponView.onDryFire(); startAutoFire() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> autoFire = false
                }
                true
            }
        }
        add(fire, 104, Gravity.BOTTOM or Gravity.END, r = 18, b = 92)

        // Run: hold to sprint (bottom-right, as in the screenshot). Disables Fire/ADS.
        val run = circle("run", "RUN", 68, dark, 13f).apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (isEnabled) setSprinting(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setSprinting(false)
                }
                true
            }
        }
        add(run, 68, Gravity.BOTTOM or Gravity.END, r = 18, b = 14)

        // ADS: hold, left of Run/Fire. Local aim state until genuine 3D ADS (Milestone F).
        val ads = circle("ads", "ADS", 68, dark, 13f).apply {
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (isEnabled && !sprinting) setAds(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> setAds(false)
                }
                true
            }
        }
        add(ads, 68, Gravity.BOTTOM or Gravity.END, r = 96, b = 14)

        // Scope: above ADS, tap-toggle, optic weapons only. Live digital magnification of the
        // camera scene (Milestone F); brackets/reticle share the same zoom transform.
        val scope = circle("scope", "SCOPE", 58, dark, 10f).apply {
            setOnClickListener { setScope(!scopeOn) }
        }
        add(scope, 58, Gravity.BOTTOM or Gravity.END, r = 101, b = 90)

        // Bottom-centre utility row: Reload | Grenade (2) | Medical (3).
        val utility = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        fun slot(key: String, label: String, onClick: () -> Unit): Button =
            Button(act).apply {
                text = label; textSize = 11f; setTextColor(0xFFFFFFFF.toInt()); isAllCaps = false
                background = Ui.glass(dark, 10, 0x663DDC97); minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(Ui.dp(2), 0, Ui.dp(2), 0)
                setOnClickListener { onClick() }
                controls[key] = this
            }
        utility.addView(slot("reload", "RELOAD") { rt.reload() }, LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(56)))
        utility.addView(slot("grenade", "GRENADE\n2") { if (rt.grenade()) weaponView.onGrenade() },
            LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(56)).also { it.leftMargin = Ui.dp(8) })
        utility.addView(slot("medical", "MEDICAL\n3") { if (rt.medical()) weaponView.onMedical() },
            LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(56)).also { it.leftMargin = Ui.dp(8) })
        root.addView(utility, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = Ui.dp(14) })

        // Weapon switch: tap the ammo panel (bottom-left), with a visible swap label.
        val swap = Button(act).apply {
            text = "⇄ SWITCH"; textSize = 11f; setTextColor(0xFFFFFFFF.toInt()); isAllCaps = false
            background = Ui.glass(0x990A1420.toInt(), 10, 0x663DDC97); minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, 0, Ui.dp(8), 0)
            setOnClickListener { rt.switchWeapon() }
            setOnLongClickListener { weaponView.onInspect(); rt.inspectSound(); true }
            controls["swap"] = this
        }
        root.addView(swap, FrameLayout.LayoutParams(Ui.dp(196), Ui.dp(52), Gravity.BOTTOM or Gravity.START).also {
            it.leftMargin = Ui.dp(12); it.bottomMargin = Ui.dp(14)
        })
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
        if (on && rt.currentWeapon().id != "sniper") {
            act.toast("Scope is only fitted on the sniper")
            return
        }
        scopeOn = on
        val zoom = if (on) 3f else 1f
        preview.scaleX = zoom
        preview.scaleY = zoom
        overlay.scopeZoom = zoom
        weaponView.visibility = if (on) android.view.View.INVISIBLE else android.view.View.VISIBLE
        controls["scope"]?.text = if (on) "SCOPE\n3x" else "SCOPE"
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

    private fun setCtl(key: String, enabled: Boolean) { controls[key]?.let { it.isEnabled = enabled; it.alpha = if (enabled) 1f else 0.4f } }

    private fun refreshControls() {
        val v = rt.mirror.view ?: return
        val me = v.player(link.myId)
        val alive = me?.alive == true && v.phase == Phase.RUNNING
        setCtl("fire", alive && !sprinting)
        setCtl("ads", alive && !sprinting)
        setCtl("run", alive)
        setCtl("reload", alive)
        setCtl("swap", alive)
        setCtl("scope", alive && rt.currentWeapon().id == "sniper")
        // Milestone G: live counts from host snapshot
        setCtl("grenade", alive && !sprinting && (me?.grenades ?: 0) > 0)
        setCtl("medical", alive && !sprinting && (me?.medical ?: 0) > 0 && me?.healing != true)
        controls["grenade"]?.text = "GRENADE\n${me?.grenades ?: 0}"
        controls["medical"]?.text = if (me?.healing == true) "HEALING…" else "MEDICAL\n${me?.medical ?: 0}"
        controls["run"]?.text = if (sprinting) "RUN\n${me?.stamina ?: 0}" else "RUN"
        // Milestone E: keep the 3D weapon tied to real weapon state
        if (rt.damageFlashUntil != lastDamageFlash) {
            lastDamageFlash = rt.damageFlashUntil
            weaponView.onDamage()
        }
        weaponView.setWeapon(rt.currentWeapon().id)
        if (scopeOn && rt.currentWeapon().id != "sniper") setScope(false)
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
