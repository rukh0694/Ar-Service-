package care.app

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import care.core.MatchMode
import care.face.EnrollmentSession
import care.face.FaceConfig
import care.face.QualityLabel

/**
 * Guided on-phone enrollment of ONE consenting player. The camera frame is converted, a face is detected, an embedding is
 * computed and the frame is discarded immediately: no photo is ever saved. Only the embeddings of an accepted, successful
 * enrollment are kept (in memory + Keystore-encrypted file) until a deletion rule fires.
 */
class FaceCapture(private val act: MainActivity, private val targetId: Int, private val targetName: String, private val onDone: (Boolean) -> Unit) {
    val root = FrameLayout(act)
    private val preview = PreviewView(act).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    private val prompt = TextView(act)
    private val status = TextView(act)
    private val session = EnrollmentSession(targetId)
    private val lock = Any()
    private val engine = act.faceService.acquireEngine()
    private val conv = FrameConverter()
    private val handler = Handler(Looper.getMainLooper())
    private var camera: CameraController? = null
    private var running = false
    @Volatile private var hint = "Starting camera…"
    @Volatile private var facesInView = 0
    private var lastRun = 0L
    private var lastEmbed = 0L
    private lateinit var saveBtn: android.widget.Button

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        val top = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xB30D131A.toInt()); setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(10)) }
        top.addView(Ui.tv(act, "Enrolling: $targetName", 18f, Ui.ACCENT, true))
        prompt.setTextColor(Ui.TEXT); prompt.textSize = 17f
        status.setTextColor(Ui.MUTED); status.textSize = 13f
        top.addView(prompt); top.addView(status)
        top.addView(Ui.note(act, "Only $targetName should be in view. No photo is saved; only a numeric face template is kept on this phone and deleted at match end.", Ui.MUTED))
        root.addView(top, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.TOP))
        val bar = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(16)); setBackgroundColor(0xB30D131A.toInt()) }
        bar.addView(Ui.btn(act, "Cancel") { finish(false) }, Ui.lp(0, Ui.WRAP, 0, 1f))
        bar.addView(Ui.btn(act, "Retake") { synchronized(lock) { session.clear() }; hint = "Samples cleared - start again" }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
        saveBtn = Ui.btn(act, "Save", false, true) { save() }
        bar.addView(saveBtn, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
        root.addView(bar, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM))
    }

    fun start() {
        running = true
        act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        camera = CameraController(
            act, act, preview,
            Profile.fromId(act.prefs.graphics)?.let { if (it == Profile.LOW) Profile.BALANCED else if (it == Profile.ULTRA || it == Profile.MAXIMUM) Profile.HIGH else it } ?: Profile.BALANCED,
            onImage = ::onImage,
            onError = { hint = "Camera error: $it" }
        ).also { it.start() }
        handler.post(ui)
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        camera?.stop(); camera = null
        synchronized(lock) { session.clear() }
        conv.release()
        act.faceService.releaseEngine()
        act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finish(ok: Boolean) { stop(); onDone(ok) }

    private fun save() {
        val (q, t) = synchronized(lock) { Pair(session.quality(), session.result()) }
        if (t.isEmpty() || q.label == QualityLabel.POOR) { act.toast("Enrollment not good enough yet: ${q.note}"); return }
        if (!act.faceService.enroll(targetId, t, q.score)) { act.toast("Cannot save: $targetName has not consented"); return }
        act.toast("$targetName enrolled ✓ quality ${q.label.name.lowercase()} (${q.score}/100)")
        finish(true)
    }

    private fun onImage(img: ImageProxy) {
        if (!running) return
        if (!engine.available) { hint = "Face engine unavailable: ${engine.error}"; return }
        val now = SystemClock.elapsedRealtime()
        if (now - lastRun < 120) return
        lastRun = now
        val bgr = conv.toUprightBgr(img, img.imageInfo.rotationDegrees)
        val dets = engine.detect(bgr)
        facesInView = dets.size
        if (dets.isEmpty()) { hint = "No face found - point the camera at $targetName"; return }
        val sorted = dets.sortedByDescending { it.w * it.h }
        if (sorted.size > 1 && sorted[1].w * sorted[1].h > 0.35 * sorted[0].w * sorted[0].h) { hint = "More than one face - only $targetName should be in view"; return }
        if (now - lastEmbed < 300) return
        lastEmbed = now
        val d = sorted[0]
        val emb = engine.embed(bgr, d) ?: run { hint = "Could not read the face - try again"; return }
        val r = synchronized(lock) { session.offer(emb, d) }
        hint = if (r.accepted) "Captured ✓" else r.reason
    }

    private val ui = object : Runnable {
        override fun run() {
            if (!running) return
            val (next, q, complete) = synchronized(lock) { Triple(session.nextPose(), session.quality(), session.isComplete()) }
            prompt.text = (next?.prompt ?: "Great - tap Save (or keep moving for more samples)")
            status.text = "$hint\nSamples ${q.samples}/${EnrollmentSession.TARGET_SAMPLES} • angles ${q.poses} • quality ${q.label.name} ${q.score}/100" + (if (q.note != "ok") " (${q.note})" else "") + "\nFaces in view: $facesInView"
            saveBtn.isEnabled = complete; saveBtn.alpha = if (complete) 1f else 0.45f
            handler.postDelayed(this, 200)
        }
    }
}

private var activeCapture: FaceCapture? = null

fun MainActivity.stopFaceCapture() { activeCapture?.stop(); activeCapture = null; showFaceSetup() }

fun MainActivity.showFaceSetup() {
    val s = session ?: return showMenu()
    val link = s.link ?: return showMenu()
    val (root, c) = Ui.page(this, "Face Identity Setup", "Optional mode • offline • you decide", prefs.largeText) { showLobby() }
    val modelsOk = FaceEngine.modelsBundled(this)
    val explain = Ui.card(this)
    explain.addView(Ui.tv(this, "How face identity works here", 15f, Ui.ACCENT, true))
    explain.addView(Ui.note(this, "• Each player first gives CONSENT on their own phone.\n• Then every other phone enrolls that player locally (guided face samples). Templates are never sent between phones.\n• No photo is saved - only a numeric face template, encrypted with an Android Keystore key.\n• Only enrolled, consenting players can ever be named. Everyone else shows as UNKNOWN.\n• All templates are deleted when you withdraw consent, delete them, leave the match, or the match ends (host rule: ${(link.mirror.view?.settings?.retention ?: care.core.FaceRetention.MATCH_END).name.lowercase().replace('_', ' ')}).", Ui.TEXT))
    c.addView(explain, Ui.lp(top = 8))
    if (!modelsOk) c.addView(Ui.note(this, "This build does not contain the face model files, so enrollment is disabled. See docs/MODELS.md (the GitHub build step 'Fetch face models' must succeed).", Ui.RED), Ui.lp(top = 6))

    val mine = Ui.card(this); c.addView(mine, Ui.lp(top = 10))
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(list, Ui.lp(top = 10))
    val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(foot, Ui.lp(top = 10))
    var lastSig = ""
    val loop = object : Runnable {
        override fun run() {
            if (screen != "facesetup") return
            val v = link.mirror.view
            faceService.syncConsent(v)
            val me = v?.player(link.myId)
            val sig = v?.players?.joinToString(";") { "${it.id},${it.faceConsent},${it.connected},${faceService.bank.qualityOf(it.id)},${it.team},${faceService.bodyBank.viewsOf(it.id).size}" } + modelsOk
            if (sig != lastSig) {
                lastSig = sig ?: ""
                mine.removeAllViews()
                val consented = me?.faceConsent == true
                mine.addView(Ui.tv(this@showFaceSetup, "Your consent", 15f, Ui.ACCENT, true))
                mine.addView(Ui.note(this@showFaceSetup, "I agree that the other players' phones may enroll my face in this match, store a numeric template of it (not a photo) on their own phone until the match ends or I withdraw, and use it to recognise me during play. I can withdraw at any time.", Ui.TEXT))
                mine.addView(Ui.btn(this@showFaceSetup, if (consented) "Consent given ✓ - tap to WITHDRAW" else "I CONSENT to face enrollment", true, !consented) {
                    link.lobby("fconsent" to !consented)
                    if (consented) toast("Consent withdrawn: other phones will delete your template")
                }, Ui.lp(top = 8))
                list.removeAllViews()
                list.addView(Ui.tv(this@showFaceSetup, "Enroll the other players on this phone", 15f, Ui.ACCENT, true))
                val others = v?.players?.filter { it.id != link.myId } ?: emptyList()
                if (others.isEmpty()) list.addView(Ui.note(this@showFaceSetup, "No other players yet."))
                for (p in others) {
                    val card = Ui.card(this@showFaceSetup)
                    val q = faceService.bank.qualityOf(p.id)
                    val state = when { !p.connected -> "offline"; !p.faceConsent -> "waiting for their consent"; q != null -> "enrolled ✓ quality $q/100"; else -> "consented - not enrolled yet" }
                    card.addView(Ui.tv(this@showFaceSetup, "#${p.id} ${p.name}" + if (v?.settings?.mode == MatchMode.SQUAD) "  [${Ui.teamName(p.team)}]" else "", 15f, if (v?.settings?.mode == MatchMode.SQUAD) Ui.teamColor(p.team) else Ui.TEXT, true))
                    card.addView(Ui.note(this@showFaceSetup, state, if (q != null) Ui.ACCENT else Ui.MUTED))
                    val bodyViews = faceService.bodyBank.viewsOf(p.id).map { it.first.name.lowercase() }
                    card.addView(Ui.note(this@showFaceSetup,
                        if (bodyViews.isEmpty()) "Body views: none yet (needed for back/side identification)"
                        else "Body views: ${bodyViews.joinToString(", ")}",
                        if (bodyViews.isEmpty()) Ui.MUTED else Ui.ACCENT))
                    val row = Ui.row(this@showFaceSetup)
                    row.addView(Ui.btn(this@showFaceSetup, if (q != null) "Retake" else "Enroll", p.faceConsent && p.connected && modelsOk) { beginCapture(p.id, p.name) }, Ui.lp(0, Ui.WRAP, 0, 1f))
                    row.addView(Ui.btn(this@showFaceSetup, "Body views", p.faceConsent && p.connected) { beginBodyCapture(p.id, p.name) }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
                    row.addView(Ui.btn(this@showFaceSetup, "Delete", q != null) { faceService.delete(p.id); lastSig = ""; toast("Deleted ${p.name}'s template") }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
                    card.addView(row, Ui.lp(top = 6))
                    list.addView(card, Ui.lp(top = 8))
                }
                foot.removeAllViews()
                foot.addView(Ui.btn(this@showFaceSetup, "Delete ALL enrollments on this phone", !faceService.bank.isEmpty()) { faceService.purge("user request"); lastSig = ""; toast("All face templates deleted") })
                foot.addView(Ui.btn(this@showFaceSetup, "Done", true, true) { showLobby() }, Ui.lp(top = 8))
            }
            if (link.mirror.view?.phase == care.core.Phase.RUNNING) { startGame(); return }
            handler.postDelayed(this, 700)
        }
    }
    setScreen("facesetup", root)
    handler.post(loop)
}

private fun MainActivity.beginCapture(id: Int, name: String) {
    ensureCamera {
        handler.removeCallbacksAndMessages(null)
        val cap = FaceCapture(this, id, name) { showFaceSetup() }
        activeCapture = cap
        screen = "facecapture"
        applyPortrait() // enrollment is outside a match: portrait
        applySafeInsets(cap.root)
        setContentView(cap.root)
        cap.start()
    }
}

/**
 * Milestone D body-view enrollment: front/back/left/right/walking appearance views in normal
 * clothing, with consent. A view is saved only when the person detector actually finds the
 * player; no photo is stored, only the numeric appearance descriptor (memory-only).
 */
class BodyCapture(private val act: MainActivity, private val targetId: Int, private val targetName: String, private val onDone: () -> Unit) {
    val root = FrameLayout(act)
    private val preview = PreviewView(act).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    private val prompt = TextView(act)
    private val status = TextView(act)
    private val detector = PersonDetector()
    private val conv = FrameConverter()
    private val handler = Handler(Looper.getMainLooper())
    private var camera: CameraController? = null
    private var running = false
    private val kinds = listOf(
        care.face.BodyViewKind.FRONT to "Face the camera, full body in view",
        care.face.BodyViewKind.BACK to "Turn your BACK to the camera, full body in view",
        care.face.BodyViewKind.LEFT to "Turn your LEFT side to the camera",
        care.face.BodyViewKind.RIGHT to "Turn your RIGHT side to the camera",
        care.face.BodyViewKind.WALKING to "Walk naturally across the view"
    )
    private var step = 0
    @Volatile private var latest: care.face.BodyDescriptor? = null
    @Volatile private var peopleInView = 0
    private var lastRun = 0L

    init {
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(preview, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        val top = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xB30D131A.toInt()); setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(10)) }
        top.addView(Ui.tv(act, "Body views: $targetName", 18f, Ui.ACCENT, true))
        prompt.setTextColor(Ui.TEXT); prompt.textSize = 17f
        status.setTextColor(Ui.MUTED); status.textSize = 13f
        top.addView(prompt); top.addView(status)
        top.addView(Ui.note(act, "Normal clothing, no markers or special equipment. Only $targetName should be in view. No photo is saved; only a numeric appearance template is kept on this phone until the match ends or consent is withdrawn.", Ui.MUTED))
        root.addView(top, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.TOP))
        val bar = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(16)); setBackgroundColor(0xB30D131A.toInt()) }
        bar.addView(Ui.btn(act, "Cancel") { finish() }, Ui.lp(0, Ui.WRAP, 0, 1f))
        bar.addView(Ui.btn(act, "Skip view") { advance() }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
        bar.addView(Ui.btn(act, "Capture view", true, true) { capture() }, Ui.lp(0, Ui.WRAP, 0, 1f).also { it.leftMargin = Ui.dp(8) })
        root.addView(bar, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM))
        updatePrompt()
    }

    private fun updatePrompt() {
        prompt.text = if (step < kinds.size) "Step ${step + 1}/${kinds.size}: ${kinds[step].second}" else "All body views captured"
    }

    private fun capture() {
        val d = latest
        if (step >= kinds.size) { finish(); return }
        if (d == null || peopleInView != 1) {
            act.toast("No single person detected yet - step back so the full body is visible")
            return
        }
        if (!act.faceService.enrollBody(targetId, kinds[step].first, d)) {
            act.toast("Cannot save: $targetName has not consented")
            return
        }
        act.toast("${kinds[step].first.name.lowercase()} view saved ✓")
        advance()
    }

    private fun advance() {
        step++
        latest = null
        if (step >= kinds.size) finish() else updatePrompt()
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
        running = false
        handler.removeCallbacksAndMessages(null)
        camera?.stop(); camera = null
        detector.release()
        conv.release()
        act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finish() { stop(); onDone() }

    private fun onImage(img: ImageProxy) {
        if (!running || !detector.available) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRun < 250) return
        lastRun = now
        val bgr = conv.toUprightBgr(img, img.imageInfo.rotationDegrees)
        val dets = detector.detect(bgr)
        peopleInView = dets.size
        latest = dets.maxByOrNull { it.box.h }?.descriptor
    }

    private val ui = object : Runnable {
        override fun run() {
            if (!running) return
            status.text = when {
                !detector.available -> "Person detector unavailable: ${detector.error}"
                peopleInView == 0 -> "No person detected - step back, full body in view, good light"
                peopleInView > 1 -> "More than one person - only $targetName should be in view"
                else -> "Person detected ✓ - tap Capture view"
            }
            handler.postDelayed(this, 250)
        }
    }
}

private var activeBodyCapture: BodyCapture? = null

fun MainActivity.stopBodyCapture() { activeBodyCapture?.stop(); activeBodyCapture = null; showFaceSetup() }

private fun MainActivity.beginBodyCapture(id: Int, name: String) {
    ensureCamera {
        handler.removeCallbacksAndMessages(null)
        val cap = BodyCapture(this, id, name) { showFaceSetup() }
        activeBodyCapture = cap
        screen = "bodycapture"
        applyPortrait()
        applySafeInsets(cap.root)
        setContentView(cap.root)
        cap.start()
    }
}
