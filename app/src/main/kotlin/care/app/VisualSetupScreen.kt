package care.app

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import care.core.MatchMode
import care.visual.AppearanceDescriptor
import care.visual.RegistrationView

/**
 * Visual participant registration for the current match. Each phone registers the other
 * consenting participants locally from front/back/left/right/walking body views. The pose
 * model must actually detect exactly one person before a view can be captured. No photo,
 * facial data or camera footage is stored or sent anywhere; only a numeric clothing/
 * appearance descriptor is kept in memory until match end, leaving, or consent withdrawal.
 */
class VisualCapture(
    private val act: MainActivity,
    private val targetId: Int,
    private val targetName: String,
    private val onDone: () -> Unit
) {
    val root = FrameLayout(act)
    private val preview = PreviewView(act).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    private val prompt = TextView(act)
    private val status = TextView(act)
    private val engine = act.visualService.acquireEngine()
    private val conv = FrameConverter()
    private val handler = Handler(Looper.getMainLooper())
    private var camera: CameraController? = null
    private var running = false
    private val views = listOf(
        RegistrationView.FRONT to "Face the camera, full body in view",
        RegistrationView.BACK to "Turn your BACK to the camera, full body in view",
        RegistrationView.LEFT to "Turn your LEFT side to the camera",
        RegistrationView.RIGHT to "Turn your RIGHT side to the camera",
        RegistrationView.WALKING to "Walk naturally across the view"
    )
    private var step = 0
    @Volatile private var latest: AppearanceDescriptor? = null
    @Volatile private var peopleInView = 0
    @Volatile private var usablePoints = 0
    private var lastRun = 0L

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xB30D131A.toInt())
            setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(10))
        }
        top.addView(Ui.tv(act, "Visual registration: $targetName", 18f, Ui.ACCENT, true))
        prompt.setTextColor(Ui.TEXT); prompt.textSize = 17f
        status.setTextColor(Ui.MUTED); status.textSize = 13f
        top.addView(prompt); top.addView(status)
        top.addView(Ui.note(act, "Normal clothing, no markers or special equipment. Only $targetName should be in view. No photo is saved; only clothing/appearance numbers stay on this phone until the match ends or consent is withdrawn.", Ui.MUTED))
        root.addView(top, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.TOP))
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(16))
            setBackgroundColor(0xB30D131A.toInt())
        }
        bar.addView(Ui.btn(act, "Cancel") { finish() }, Ui.lp(0, Ui.WRAP, 0, 1f))
        bar.addView(Ui.btn(act, "Skip view") { advance() }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
        bar.addView(Ui.btn(act, "Capture view", true, true) { capture() }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
        root.addView(bar, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM))
        updatePrompt()
    }

    private fun updatePrompt() {
        prompt.text = if (step < views.size) "Step ${step + 1}/${views.size}: ${views[step].second}" else "All visual views captured"
    }

    private fun capture() {
        val d = latest
        if (step >= views.size) { finish(); return }
        if (d == null || peopleInView != 1) {
            act.toast("No single person detected yet - step back so the full body is visible")
            return
        }
        val view = act.session?.link?.mirror?.view
        if (!act.visualService.register(targetId, views[step].first, d, view)) {
            act.toast("Cannot save: $targetName has not consented")
            return
        }
        act.toast("${views[step].first.name.lowercase()} view saved ✓")
        advance()
    }

    private fun advance() {
        step++
        latest = null
        if (step >= views.size) finish() else updatePrompt()
    }

    fun start() {
        running = true
        act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        camera = CameraController(
            act, act, preview, Profile.BALANCED,
            onImage = ::onImage,
            onError = { status.text = "Camera error: $it" }
        ).also { it.start() }
        handler.post(ui)
    }

    fun stop() {
        if (!running && camera == null) return
        running = false
        handler.removeCallbacksAndMessages(null)
        camera?.stop(); camera = null
        conv.release()
        act.visualService.releaseEngine()
        act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finish() { stop(); onDone() }

    private fun onImage(img: ImageProxy) {
        if (!running || !engine.available) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRun < 200) return
        lastRun = now
        val bgr = conv.toUprightBgr(img, img.imageInfo.rotationDegrees)
        val dets = engine.detect(bgr)
        peopleInView = dets.size
        val best = dets.maxByOrNull { it.box.h }
        usablePoints = best?.usableKeypoints ?: 0
        latest = if (dets.size == 1) best?.descriptor else null
    }

    private val ui = object : Runnable {
        override fun run() {
            if (!running) return
            status.text = when {
                !engine.available -> "Visual pose model unavailable: ${engine.error}"
                peopleInView == 0 -> "No person detected - step back, full body in view, good light"
                peopleInView > 1 -> "More than one person - only $targetName should be in view"
                else -> "Person detected ✓ ($usablePoints body points) - tap Capture view"
            }
            handler.postDelayed(this, 250)
        }
    }
}

private var activeVisualCapture: VisualCapture? = null

fun MainActivity.stopVisualCapture() { activeVisualCapture?.stop(); activeVisualCapture = null; showVisualSetup() }

fun MainActivity.showVisualSetup() {
    val s = session ?: return showMenu()
    val link = s.link ?: return showMenu()
    val (root, c) = Ui.page(this, "Visual ID Setup", "Marker-free • offline • you decide", prefs.largeText) { showLobby() }
    val modelOk = VisualPoseEngine.modelBundled(this)
    val explain = Ui.card(this)
    explain.addView(Ui.tv(this, "How Visual ID works here", 15f, Ui.ACCENT, true))
    explain.addView(Ui.note(this, "• Each player first gives CONSENT on their own phone.\n• Then every other phone registers that player's front, back, left, right and walking body views locally.\n• CARE detects people and body points, then compares chest/leg clothing colours, patterns and proportions. It does not use facial recognition.\n• No photo or camera footage is saved or sent between phones. Appearance numbers stay in memory on this phone and are deleted at match end, when leaving, or when consent is withdrawn.\n• Only registered, consenting players can ever be named. Everyone else shows as UNKNOWN.", Ui.TEXT))
    c.addView(explain, Ui.lp(top = 8))
    if (!modelOk) c.addView(Ui.note(this, "This build does not contain the RTMO visual pose model, so Visual ID registration is disabled. Marker Mode is unaffected.", Ui.RED), Ui.lp(top = 6))

    val mine = Ui.card(this); c.addView(mine, Ui.lp(top = 10))
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(list, Ui.lp(top = 10))
    val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(foot, Ui.lp(top = 10))
    var lastSig = ""
    val loop = object : Runnable {
        override fun run() {
            if (screen != "visualsetup") return
            val v = link.mirror.view
            visualService.syncConsent(v)
            val me = v?.player(link.myId)
            val sig = v?.players?.joinToString(";") { "${it.id},${it.visualConsent},${it.connected},${visualService.bank.viewsOf(it.id).size},${it.team}" } + modelOk
            if (sig != lastSig) {
                lastSig = sig ?: ""
                mine.removeAllViews()
                val consented = me?.visualConsent == true
                mine.addView(Ui.tv(this@showVisualSetup, "Your consent", 15f, Ui.ACCENT, true))
                mine.addView(Ui.note(this@showVisualSetup, "I agree that the other players' phones may register my body/clothing appearance for this match, keep those numbers only on their own phone until the match ends or I withdraw, and use them to match me during play. No facial recognition is used. I can withdraw at any time.", Ui.TEXT))
                mine.addView(Ui.btn(this@showVisualSetup, if (consented) "Consent given ✓ - tap to WITHDRAW" else "I CONSENT to visual registration", true, !consented) {
                    link.lobby("vconsent" to !consented)
                    if (consented) toast("Consent withdrawn: other phones will delete your registration")
                }, Ui.lp(top = 8))
                list.removeAllViews()
                list.addView(Ui.tv(this@showVisualSetup, "Register the other players on this phone", 15f, Ui.ACCENT, true))
                val others = v?.players?.filter { it.id != link.myId } ?: emptyList()
                if (others.isEmpty()) list.addView(Ui.note(this@showVisualSetup, "No other players yet."))
                for (p in others) {
                    val card = Ui.card(this@showVisualSetup)
                    val registered = visualService.bank.viewsOf(p.id).map { it.first.name.lowercase() }
                    val state = when {
                        !p.connected -> "offline"
                        !p.visualConsent -> "waiting for their consent"
                        registered.size >= 3 -> "registered ✓ (${registered.joinToString(", ")})"
                        registered.isNotEmpty() -> "partly registered (${registered.joinToString(", ")}) - capture more views"
                        else -> "consented - not registered yet"
                    }
                    card.addView(Ui.tv(this@showVisualSetup, "#${p.id} ${p.name}" + if (v?.settings?.mode == MatchMode.SQUAD) "  [${Ui.teamName(p.team)}]" else "", 15f, if (v?.settings?.mode == MatchMode.SQUAD) Ui.teamColor(p.team) else Ui.TEXT, true))
                    card.addView(Ui.note(this@showVisualSetup, state, if (registered.size >= 3) Ui.ACCENT else Ui.MUTED))
                    val row = Ui.row(this@showVisualSetup)
                    row.addView(Ui.btn(this@showVisualSetup, if (registered.isEmpty()) "Register views" else "Retake views", p.visualConsent && p.connected && modelOk) { beginVisualCapture(p.id, p.name) }, Ui.lp(0, Ui.WRAP, 0, 1f))
                    row.addView(Ui.btn(this@showVisualSetup, "Delete", registered.isNotEmpty()) { visualService.delete(p.id); lastSig = ""; toast("Deleted ${p.name}'s visual registration") }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
                    card.addView(row, Ui.lp(top = 6))
                    list.addView(card, Ui.lp(top = 8))
                }
                foot.removeAllViews()
                foot.addView(Ui.btn(this@showVisualSetup, "Delete ALL visual registrations on this phone", !visualService.bank.isEmpty()) { visualService.purge("user request"); lastSig = ""; toast("All visual registrations deleted") })
                foot.addView(Ui.btn(this@showVisualSetup, "Done", true, true) { showLobby() }, Ui.lp(top = 8))
            }
            if (link.mirror.view?.phase == care.core.Phase.RUNNING) { startGame(); return }
            handler.postDelayed(this, 700)
        }
    }
    setScreen("visualsetup", root)
    handler.post(loop)
}

private fun MainActivity.beginVisualCapture(id: Int, name: String) {
    ensureCamera {
        handler.removeCallbacksAndMessages(null)
        val cap = VisualCapture(this, id, name) { showVisualSetup() }
        activeVisualCapture = cap
        screen = "visualcapture"
        applyPortrait()
        applySafeInsets(cap.root)
        setContentView(cap.root)
        cap.start()
    }
}
