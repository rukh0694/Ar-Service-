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
    private val selfMode: Boolean = false,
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
    private var stableSince = 0L

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xB30D131A.toInt())
            setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(10))
        }
        top.addView(Ui.tv(act, if (selfMode) "Self-Enroll: $targetName" else "Manual registration: $targetName", 18f, Ui.ACCENT, true))
        prompt.setTextColor(Ui.TEXT); prompt.textSize = 17f
        status.setTextColor(Ui.MUTED); status.textSize = 13f
        top.addView(prompt); top.addView(status)
        top.addView(Ui.note(act, if (selfMode) "Prop the phone up or ask someone to hold it. Only YOU should be in view. Auto-capture runs when your full body is stable. No photo/video/face data: only numeric clothing descriptors are packaged and shared with this match after consent." else "Normal clothing, no markers or special equipment. Only $targetName should be in view. No photo is saved; only clothing/appearance numbers stay on this phone until the match ends or consent is withdrawn.", Ui.MUTED))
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
        if (selfMode) {
            act.visualService.putOwnView(views[step].first, d)
        } else {
            val view = act.session?.link?.mirror?.view
            if (!act.visualService.register(targetId, views[step].first, d, view)) {
                act.toast("Cannot save: $targetName has not consented")
                return
            }
        }
        act.toast("${views[step].first.name.lowercase()} view saved ✓")
        advance()
    }

    private fun advance() {
        step++
        latest = null
        stableSince = 0L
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
                else -> "Person detected ✓ ($usablePoints body points) - hold still for auto-capture or tap Capture view"
            }
            if (latest != null && peopleInView == 1 && usablePoints >= 8) {
                if (stableSince == 0L) stableSince = SystemClock.elapsedRealtime()
                else if (SystemClock.elapsedRealtime() - stableSince >= 1400L) { stableSince = 0L; capture(); return }
            } else stableSince = 0L
            handler.postDelayed(this, 250)
        }
    }
}

private var activeVisualCapture: VisualCapture? = null

fun MainActivity.stopVisualCapture() { activeVisualCapture?.stop(); activeVisualCapture = null; showVisualSetup() }

fun MainActivity.showVisualSetup() {
    val s = session ?: return showMenu()
    val link = s.link ?: return showMenu()
    val (root, c) = Ui.page(this, "Self-Enroll Visual ID", "Marker-free • register only yourself • share to squad", prefs.largeText) { showLobby() }
    val modelOk = VisualPoseEngine.modelBundled(this)
    val explain = Ui.card(this)
    explain.addView(Ui.tv(this, "Extraordinary Self-Enrollment", 16f, Ui.ACCENT, true))
    explain.addView(Ui.note(this, "• You register ONLY your own body on your own phone: front, back, left, right, walking.\n• CARE packages numeric clothing/appearance descriptors only. No photo, video, face points or facial recognition.\n• After your consent, the host shares that package to players in this match over the same Wi-Fi/local network, so nobody manually enrolls everyone.\n• Profiles are match-bound, checksum-checked, expire, stay memory-only, and are deleted at match end, leaving, or withdrawal.\n• Similar clothing or weak evidence still shows UNKNOWN instead of a wrong name.\n• True internet cloud relay is not faked: it needs a CARE server/account later. This build works over same Wi-Fi/hotspot now.", Ui.TEXT))
    c.addView(explain, Ui.lp(top = 8))
    if (!modelOk) c.addView(Ui.note(this, "This build does not contain the RTMO visual pose model, so Visual ID enrollment is disabled. Marker Mode is unaffected.", Ui.RED), Ui.lp(top = 6))

    val mine = Ui.card(this); c.addView(mine, Ui.lp(top = 10))
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(list, Ui.lp(top = 10))
    val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(foot, Ui.lp(top = 10))
    var lastSig = ""
    val loop = object : Runnable {
        override fun run() {
            if (screen != "visualsetup") return
            val v = link.mirror.view
            visualService.syncConsent(v)
            visualService.syncProfiles(link.mirror.profiles, v)
            val me = v?.player(link.myId)
            val sig = v?.players?.joinToString(";") { "${it.id},${it.visualConsent},${it.connected},${it.selfEnrolled},${it.selfProfileViews},${visualService.bank.viewsOf(it.id).size},${it.team}" } +
                "|" + visualService.ownViews.size + "|" + (v?.settings?.selfEnrollRequired) + modelOk
            if (sig != lastSig) {
                lastSig = sig ?: ""
                mine.removeAllViews()
                val consented = me?.visualConsent == true
                val ownCount = visualService.ownViews.size
                mine.addView(Ui.tv(this@showVisualSetup, "1) Your consent + self-enrollment", 15f, Ui.ACCENT, true))
                mine.addView(Ui.note(this@showVisualSetup, "I agree to register my own body/clothing appearance and share only the numeric descriptor package with players in this match through the host. It expires, stays memory-only, and I can withdraw/delete it at any time.", Ui.TEXT))
                mine.addView(Ui.btn(this@showVisualSetup, if (consented) "Consent given ✓ - tap to WITHDRAW + DELETE profile" else "I CONSENT to self-enrollment sharing", true, !consented) {
                    if (consented) {
                        link.deleteSelfProfile()
                        link.lobby("vconsent" to false)
                        visualService.clearOwn()
                        toast("Withdrawn: host and other phones will delete your profile")
                    } else link.lobby("vconsent" to true)
                    lastSig = ""
                }, Ui.lp(top = 8))
                val status = when {
                    me?.selfEnrolled == true -> "SHARED ✓ ${me.selfProfileViews} views distributed to squad"
                    ownCount >= 5 -> "Captured 5/5 views - ready to share"
                    ownCount >= 3 -> "Captured $ownCount/5 views - can share now, 5 is best"
                    ownCount > 0 -> "Captured $ownCount/5 views - capture at least 3"
                    else -> "Not self-enrolled yet"
                }
                mine.addView(Ui.note(this@showVisualSetup, status, if (me?.selfEnrolled == true) Ui.ACCENT else Ui.YELLOW), Ui.lp(top = 6))
                mine.addView(Ui.btn(this@showVisualSetup, if (ownCount == 0) "SELF-ENROLL MY BODY" else "Retake my self-enrollment", consented && modelOk, true) {
                    visualService.clearOwn()
                    beginVisualCapture(link.myId, me?.name ?: prefs.playerName, selfMode = true)
                }, Ui.lp(top = 8))
                mine.addView(Ui.btn(this@showVisualSetup, "SHARE MY PROFILE TO SQUAD", consented && ownCount >= 3, true) {
                    val pkg = visualService.buildOwnProfile(link.myId, consented)
                    if (pkg == null) toast("Capture at least 3 views and consent first")
                    else { link.sendSelfProfile(pkg); toast("Sharing self-enrollment profile…") }
                    lastSig = ""
                }, Ui.lp(top = 8))
                if (ownCount > 0) mine.addView(Ui.btn(this@showVisualSetup, "Delete my captured views", true) {
                    visualService.clearOwn(); lastSig = ""; toast("Your captured views deleted")
                }, Ui.lp(top = 8))

                list.removeAllViews()
                list.addView(Ui.tv(this@showVisualSetup, "2) Squad self-enrollment status", 15f, Ui.ACCENT, true))
                val players = v?.players ?: emptyList()
                if (players.isEmpty()) list.addView(Ui.note(this@showVisualSetup, "No players yet."))
                for (p in players) {
                    val card = Ui.card(this@showVisualSetup)
                    val imported = visualService.importedProfileIds().contains(p.id)
                    val registered = visualService.bank.viewsOf(p.id).size
                    val state = when {
                        !p.connected -> "offline"
                        p.selfEnrolled && imported -> "self-enrolled + shared ✓ (${p.selfProfileViews} views imported here)"
                        p.selfEnrolled -> "self-enrolled + shared ✓ (${p.selfProfileViews} views; importing…)"
                        !p.visualConsent -> "waiting for their consent + self-enrollment"
                        registered >= 3 -> "manual fallback registered here ✓ ($registered views)"
                        else -> "consented - waiting for self-enrollment share"
                    }
                    card.addView(Ui.tv(this@showVisualSetup, "#${p.id} ${p.name}" + if (p.id == link.myId) " (you)" else "" + if (v?.settings?.mode == MatchMode.SQUAD) "  [${Ui.teamName(p.team)}]" else "", 15f, if (v?.settings?.mode == MatchMode.SQUAD) Ui.teamColor(p.team) else Ui.TEXT, true))
                    card.addView(Ui.note(this@showVisualSetup, state, if (p.selfEnrolled) Ui.ACCENT else Ui.MUTED))
                    if (p.id != link.myId && v?.settings?.selfEnrollRequired == false) {
                        val row = Ui.row(this@showVisualSetup)
                        row.addView(Ui.btn(this@showVisualSetup, "Manual fallback register", p.visualConsent && p.connected && modelOk) { beginVisualCapture(p.id, p.name) }, Ui.lp(0, Ui.WRAP, 0, 1f))
                        row.addView(Ui.btn(this@showVisualSetup, "Delete here", registered > 0) { visualService.delete(p.id); lastSig = ""; toast("Deleted ${p.name}'s local registration") }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
                        card.addView(row, Ui.lp(top = 6))
                    }
                    list.addView(card, Ui.lp(top = 8))
                }
                if (v?.settings?.selfEnrollRequired == true) list.addView(Ui.note(this@showVisualSetup, "Match start is blocked until every live player is self-enrolled + shared. Host can switch to Manual fallback or Marker codes in Squad Room rules if needed.", Ui.YELLOW), Ui.lp(top = 8))

                foot.removeAllViews()
                foot.addView(Ui.btn(this@showVisualSetup, "Delete ALL visual profiles on this phone", !visualService.bank.isEmpty() || visualService.ownViews.isNotEmpty()) {
                    if (me?.selfEnrolled == true) link.deleteSelfProfile()
                    visualService.purge("user request"); lastSig = ""; toast("All visual profiles deleted here")
                })
                foot.addView(Ui.btn(this@showVisualSetup, "Done", true, true) { showLobby() }, Ui.lp(top = 8))
            }
            if (link.mirror.view?.phase == care.core.Phase.RUNNING) { startGame(); return }
            handler.postDelayed(this, 700)
        }
    }
    setScreen("visualsetup", root)
    handler.post(loop)
}

private fun MainActivity.beginVisualCapture(id: Int, name: String, selfMode: Boolean = false) {
    ensureCamera {
        handler.removeCallbacksAndMessages(null)
        val cap = VisualCapture(this, id, name, selfMode) { showVisualSetup() }
        activeVisualCapture = cap
        screen = "visualcapture"
        applyPortrait()
        applySafeInsets(cap.root)
        setContentView(cap.root)
        cap.start()
    }
}
