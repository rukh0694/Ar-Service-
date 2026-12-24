package care.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import care.core.*
import care.face.FaceDetection
import care.face.FaceTargets
import care.face.FaceTracker
import care.face.FaceView
import care.face.PersonTargets
import care.face.PersonTracker
import care.face.PersonView
import care.net.BaseLink
import care.net.ClientNode
import care.net.LinkStatus

/**
 * Per-phone game runtime: owns camera analysis, tracking, sensors, local fire input input.
 * Each phone does its own vision and rendering; only compact events go to the host (via [link]).
 */
class GameRuntime(
    private val act: MainActivity,
    private val previewView: PreviewView,
    val link: BaseLink,
    private val prefs: Prefs,
    private val profile: Profile
) {
    val mirror: ClientMirror get() = link.mirror
    val orientation = OrientationProvider(act)
    private val detector = MarkerDetector()
    private val handler = Handler(Looper.getMainLooper())
    private var camera: CameraController? = null
    private val tmLock = Any()
    private var tm: TrackManager? = null
    private var audio: WeaponAudio? = null

    @Volatile var rot = 90
    @Volatile var uw = 0
    @Volatile var uh = 0
    @Volatile var cameraError: String? = null
    @Volatile var duplicateIds: Set<Int> = emptySet()
    @Volatile var intrinsicsNote = "waiting for first frame"
    @Volatile var lastDetectionCount = 0
    val visionAvailable: Boolean get() = detector.available
    val visionError: String? get() = detector.error

    // short-lived visual feedback timestamps (SystemClock.elapsedRealtime domain)
    @Volatile var hitFlashUntil = 0L
    @Volatile var damageFlashUntil = 0L
    @Volatile var fireFlashUntil = 0L
    @Volatile var message = ""
    @Volatile var messageUntil = 0L

    private var lastFeedMs = 0L
    private var lastConsentSync = 0L
    private var skipToggle = false
    private val adaptive = care.core.AdaptiveQuality()
    private var thermalCheckedAt = 0L
    private var thermal = 0
    private var running = false

    // ---- Face Identity Mode (only used when the match rule says FACE; Marker Mode code paths are untouched)
    private val faceService get() = act.faceService
    private var faceEngine: FaceEngine? = null
    private var faceTracker: FaceTracker? = null
    private var personDetector: PersonDetector? = null
    private var personTracker: PersonTracker? = null
    @Volatile private var personViewList: List<PersonView> = emptyList()
    private var personFrameCounter = 0L
    fun personViews(): List<PersonView> = personViewList
    private var converter: FrameConverter? = null
    private var faceFrameCounter = 0L
    private var faceIntr: care.core.CameraIntrinsics? = null
    @Volatile private var faceViewList: List<FaceView> = emptyList()
    @Volatile var faceError: String? = null
    @Volatile var faceCount = 0
    val faceMode: Boolean get() = mirror.view?.settings?.idMode == IdMode.FACE
    fun faceViews(): List<FaceView> = faceViewList

    fun start() {
        running = true
        if (audio == null) audio = WeaponAudio(act, prefs)
        orientation.screenRotationDeg = screenRotationDegrees()
        orientation.start()
        if (faceMode) {
            val e = faceService.acquireEngine()
            faceEngine = e
            if (!e.available) faceError = e.error ?: "face engine unavailable"
            faceTracker = FaceTracker(faceService.bank) { faceService.bank.enrolledIds() - link.myId }
            personDetector = PersonDetector()
            personTracker = PersonTracker(faceService.bodyBank) { faceService.bank.enrolledIds() - link.myId }
            converter = FrameConverter()
        }
        camera = CameraController(
            act, act, previewView, profile,
            onImage = ::onImage,
            onError = { err -> cameraError = err; Diag.log("camera", "error: $err") },
            fullScreenLandscape = true
        ).also { it.start() }
        Diag.log("game", "runtime started; vision=${detector.available} orientation=${orientation.available}")
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        camera?.stop(); camera = null
        orientation.stop()
        detector.release()
        if (faceEngine != null) { faceEngine = null; faceService.releaseEngine() }
        converter?.release(); converter = null; faceTracker = null
        personDetector?.release(); personDetector = null; personTracker = null; personViewList = emptyList()
        audio?.release(); audio = null
        Diag.log("game", "runtime stopped, camera released")
    }

    // ------------------------------------------------------------------ vision

    private fun refreshQuality(now: Long) {
        if (profile == Profile.MAXIMUM) {
            // Milestone M: maximum graphics/analysis is not downgraded for lag or heat.
            Diag.qualityLevel = 0
            Diag.guardActive = false
            return
        }
        if (now - thermalCheckedAt > 2000) { thermalCheckedAt = now; thermal = try { Diag.thermalStatus(act) } catch (_: Throwable) { 0 } }
        adaptive.update(now, Diag.analysisMsEma, Diag.renderFps.toDouble(), thermal)
        Diag.qualityLevel = adaptive.level
        Diag.guardActive = adaptive.level > 0
    }

    private fun shouldSkip(now: Long): Boolean {
        refreshQuality(now)
        if (adaptive.analysisStride <= 1) return false
        skipToggle = !skipToggle // vision work reduced under load; UI stays responsive
        return skipToggle
    }

    private fun onImage(img: ImageProxy) {
        if (faceTracker != null) { faceFrame(img); return }
        if (!detector.available) return
        val t0 = SystemClock.elapsedRealtime()
        if (shouldSkip(t0)) { Diag.framesSkipped++; return }
        val dets = detector.detect(img)
        val o = orientation.current
        synchronized(tmLock) {
            val sizeM = (mirror.view?.settings?.markerSizeCm ?: prefs.markerCm) / 100.0
            var m = tm
            if (m == null || m.intr.imageW != img.width || m.intr.imageH != img.height) {
                val intr = CameraController.probeIntrinsics(act, img.width, img.height)
                intrinsicsNote = "${img.width}x${img.height}, f=${"%.0f".format(intr.fPx)} px, ${intr.source}"
                m = TrackManager(sizeM, intr); tm = m
                Diag.log("vision", "intrinsics: $intrinsicsNote")
            }
            m.markerSizeM = sizeM
            val r = img.imageInfo.rotationDegrees
            rot = r
            val res = m.update(t0, dets, r, o)
            duplicateIds = res.duplicates
            val (w, h) = m.uprightSize(img.width, img.height, r)
            uw = w; uh = h
            lastDetectionCount = dets.size
        }
        Diag.analysisDone((SystemClock.elapsedRealtime() - t0).toDouble(), t0)
    }

    /** Face Identity Mode analysis: detection every Nth frame (N grows when the phone is hot/slow), embeddings only for faces that are due. */
    private fun faceFrame(img: ImageProxy) {
        val eng = faceEngine ?: return
        val tr = faceTracker ?: return
        val conv = converter ?: return
        if (!eng.available) return
        val t0 = SystemClock.elapsedRealtime()
        refreshQuality(t0)
        val stride = if (profile == Profile.MAXIMUM) 1 else adaptive.analysisStride
        tr.loadFactor = stride.toDouble()
        if (faceFrameCounter++ % stride != 0L) { Diag.framesSkipped++; return }
        val r = img.imageInfo.rotationDegrees
        val bgr = conv.toUprightBgr(img, r)
        val td = SystemClock.elapsedRealtime()
        val dets: List<FaceDetection> = eng.detect(bgr)
        Diag.faceDetectMsEma = Diag.faceDetectMsEma * 0.9 + (SystemClock.elapsedRealtime() - td) * 0.1
        val now = SystemClock.elapsedRealtime()
        val req = tr.begin(now, dets)
        val embs = HashMap<Int, FloatArray>()
        if (req.isNotEmpty()) {
            val te = SystemClock.elapsedRealtime()
            for (q in req) eng.embed(bgr, dets[q.detIndex])?.let { embs[q.trackId] = it }
            Diag.faceEmbedMsEma = Diag.faceEmbedMsEma * 0.8 + (SystemClock.elapsedRealtime() - te) / req.size.coerceAtLeast(1) * 0.2
            Diag.faceEmbeds += embs.size
        }
        tr.finish(now, embs)
        var intr = faceIntr
        if (intr == null || intr.imageW != img.width || intr.imageH != img.height) {
            intr = CameraController.probeIntrinsics(act, img.width, img.height); faceIntr = intr
            intrinsicsNote = "${img.width}x${img.height}, f=${"%.0f".format(intr.fPx)} px, ${intr.source}"
        }
        rot = r; uw = bgr.cols(); uh = bgr.rows(); faceCount = dets.size
        faceViewList = tr.views(now, uw, uh, intr.fPx)
        // Milestone D: person detection + body Re-ID + unified tracking (every 3rd processed frame;
        // HOG is heavier than YuNet, and the tracker predicts between detections).
        val pd = personDetector; val pt = personTracker
        if (pd != null && pt != null && pd.available && personFrameCounter++ % (if (profile == Profile.MAXIMUM) 1L else adaptive.personEvery.toLong()) == 0L) {
            val persons = pd.detect(bgr)
            val anchors = faceViewList.filter { it.playerId != null && it.hittable }
                .map { Triple(it.playerId!!, it.u * uw, it.v * uh) }
            pt.update(now, persons, anchors)
            personViewList = pt.views(now, uw, uh, intr.fPx)
        }
        Diag.analysisDone((SystemClock.elapsedRealtime() - t0).toDouble(), t0)
    }

    fun views(): List<TrackView> {
        if (faceTracker != null) {
            val persons = PersonTargets.toTrackViews(personViewList, uw)
            if (persons.isNotEmpty()) return persons
            return FaceTargets.toTrackViews(faceViewList, uw, uh)
        }
        return markerViews()
    }

    private fun markerViews(): List<TrackView> = synchronized(tmLock) { tm?.views(SystemClock.elapsedRealtime(), rot, orientation.current) ?: emptyList() }

    /** Focal length in screen pixels for a view of size W x H (FILL_CENTER complete screen), or null before the first frame. */
    fun screenFocalPx(w: Int, h: Int): Double? {
        val intr = synchronized(tmLock) { tm?.intr } ?: faceIntr ?: return null
        if (uw == 0 || uh == 0) return null
        return intr.fPx * maxOf(w.toDouble() / uw, h.toDouble() / uh) // FILL_CENTER complete-screen scale (Milestone N)
    }

    // ------------------------------------------------------------------ input

    private fun me(): PlayerView? = mirror.view?.player(link.myId)

    fun currentWeapon(): WeaponDef {
        val p = me()
        return WeaponCatalog.get(if (mirror.weapon.slot == 0) (p?.weapon ?: WeaponCatalog.DEFAULT_PRIMARY) else WeaponCatalog.SIDEARM_ID)
    }

    fun fire(): Boolean {
        val v = mirror.view ?: return false
        val me = v.player(link.myId) ?: return false
        if (v.phase != Phase.RUNNING || !me.alive) return false
        val now = System.currentTimeMillis()
        val w = currentWeapon()
        if (!mirror.weapon.canFire(now)) {
            if (mirror.weapon.ammo[mirror.weapon.slot] <= 0) audio?.empty()
            toast(if (mirror.weapon.ammo[mirror.weapon.slot] <= 0 || now < mirror.weapon.reloadUntil) "Reloading / empty" else "Wait"); return false
        }
        mirror.weapon.onFire(now, w)
        val pick = Targeting.pick(views(), uw, uh) { id ->
            val p = v.player(id)
            p != null && p.alive && p.id != me.id && (v.settings.friendlyFire || !v.sameTeam(me, p))
        }
        val cap = if (faceMode) minOf(w.maxRange, (v.settings.faceMaxRangeM).toDouble()) else w.maxRange
        val inRange = pick != null && pick.distM <= cap * 1.02
        link.fire(mirror.weapon.slot, if (inRange) pick!!.markerId else -1, pick?.distM ?: 0.0, pick?.confidence ?: Confidence.LOST)
        fireFlashUntil = SystemClock.elapsedRealtime() + 90
        vibrate(when (w.id) { "sniper" -> 70; "shotgun" -> 60; "pistol" -> 28; else -> 22 })
        audio?.fire(w.id)
        return true
    }

    fun reload(): Boolean {
        val now = System.currentTimeMillis()
        val before = mirror.weapon.reloadUntil
        mirror.weapon.onReload(now, currentWeapon())
        if (mirror.weapon.reloadUntil == before) return false
        audio?.reload(currentWeapon().id)
        link.reload()
        return true
    }

    fun switchWeapon() {
        val slot = 1 - mirror.weapon.slot
        mirror.weapon.slot = slot
        audio?.switchWeapon(currentWeapon().id)
        link.switchSlot(slot)
    }

    /** Milestone G: throw a grenade at the currently identified target (host validates). */
    fun grenade(): Boolean {
        val v = mirror.view ?: return false
        val me = v.player(link.myId) ?: return false
        if (v.phase != Phase.RUNNING || !me.alive) return false
        if (me.grenades <= 0) { toast("No grenades left"); audio?.empty(); return false }
        val pick = Targeting.pick(views(), uw, uh) { id ->
            val p = v.player(id)
            p != null && p.alive && p.id != me.id && (v.settings.friendlyFire || !v.sameTeam(me, p))
        }
        if (pick == null) { toast("No identified target for grenade"); return false }
        link.grenade(pick.markerId, pick.distM, pick.confidence)
        toast("Grenade thrown!")
        audio?.grenadeThrow()
        vibrate(60)
        return true
    }

    fun medical(): Boolean {
        val v = mirror.view ?: return false
        val me = v.player(link.myId) ?: return false
        if (v.phase != Phase.RUNNING || !me.alive) return false
        if (me.medical <= 0) { toast("No medical kits left"); audio?.empty(); return false }
        if (me.hp >= PlayerRules.MAX_HP) { toast("Health already full"); return false }
        link.medical()
        audio?.healStart()
        toast("Healing… do not fire")
        return true
    }

    fun adsSound(on: Boolean) { audio?.ads(on) }
    fun inspectSound() { audio?.inspect(currentWeapon().id) }

    fun sprint(on: Boolean) { link.sprint(on) }

    fun toast(text: String) { message = text; messageUntil = SystemClock.elapsedRealtime() + 1800 }

    // ------------------------------------------------------------------ periodic work (UI thread)

    /** Called every UI frame before drawing. */
    private fun screenRotationDegrees(): Int = when (act.display?.rotation) { android.view.Surface.ROTATION_90 -> 90; android.view.Surface.ROTATION_180 -> 180; android.view.Surface.ROTATION_270 -> 270; else -> 0 }

    fun uiTick() {
        val nowWall = System.currentTimeMillis()
        orientation.screenRotationDeg = screenRotationDegrees()
        if (faceTracker != null && nowWall - lastConsentSync > 500) { lastConsentSync = nowWall; faceService.syncConsent(mirror.view) }
        mirror.weapon.tickReload(nowWall, currentWeapon())
        val v = mirror.view ?: return
        // feed-driven feedback
        var maxMs = lastFeedMs
        for (e in mirror.feed) {
            if (e.timeMs <= lastFeedMs) continue
            if (e.timeMs > maxMs) maxMs = e.timeMs
            when (e.kind) {
                "HIT" -> if (e.victim == link.myId) { damageFlashUntil = SystemClock.elapsedRealtime() + 250; vibrate(90) }
                    else if (e.actor == link.myId) { hitFlashUntil = SystemClock.elapsedRealtime() + 250; audio?.hit() }
                "BOOM" -> { audio?.grenadeBoom(); if (e.victim == link.myId) { damageFlashUntil = SystemClock.elapsedRealtime() + 350; vibrate(200) } }
                "HEAL" -> if (e.actor == link.myId) { audio?.heal(); toast("Healed") }
                "ELIM" -> if (e.victim == link.myId) { vibrate(400); toast("You were eliminated") } else if (e.actor == link.myId) { toast("Elimination!"); audio?.elim() }
            }
        }
        lastFeedMs = maxMs
    }

    // ------------------------------------------------------------------ status text

    /** Returns (label, colour). Late updates are shown as stale rather than pretending they are current. */
    fun netState(): Pair<String, Int> {
        val v = mirror.view
        val age = if (v == null) Long.MAX_VALUE else System.currentTimeMillis() - v.recvMs
        val l = link
        if (l is ClientNode) {
            when (l.status) {
                LinkStatus.RECONNECTING -> return Pair("RECONNECTING", Ui.YELLOW)
                LinkStatus.HOST_LOST -> return Pair("HOST LOST", Ui.RED)
                else -> {}
            }
        }
        val rtt = (l as? ClientNode)?.rttMs ?: 0.0
        return when {
            v == null -> Pair("NO DATA", Ui.RED)
            age >= 3000 -> Pair("STALE ${age / 1000}s", Ui.RED)
            age >= 1500 || rtt > 300 -> Pair("POOR" + (if (rtt > 0) " ${rtt.toInt()}ms" else ""), Ui.YELLOW)
            rtt > 120 -> Pair("FAIR ${rtt.toInt()}ms", Ui.YELLOW)
            else -> Pair("GOOD" + (if (rtt > 0) " ${rtt.toInt()}ms" else if (l.isHost) " (host)" else ""), Ui.ACCENT)
        }
    }

    private fun vibrate(ms: Long) {
        if (!prefs.vibration) return
        try {
            val vib = act.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Throwable) {}
    }

}
