package care.app

import android.Manifest
import android.app.AlertDialog
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Single-activity router. Screens are plain Kotlin view builders (see MenuScreens / LobbyScreens / ResultsScreen).
 *
 * Orientation (V4.0 §5, Milestone B1): portrait everywhere outside a match;
 * sensor-landscape only while the match screen is showing. The manifest
 * declares portrait; startGame() switches to landscape and every exit path
 * (leaveMatch, showResults, setScreen to a non-game screen) restores portrait.
 * configChanges keeps the Activity (and therefore session/match state) alive
 * across the rotation instead of recreating it.
 */
class MainActivity : AppCompatActivity() {
    lateinit var prefs: Prefs
    lateinit var caps: DeviceCaps
    var session: MatchSession? = null
    val faceService: FaceService get() = (application as CareApp).faceService
    var game: GameScreen? = null
    var screen = "menu"
    val handler = Handler(Looper.getMainLooper())
    private var pendingCamera: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyPortrait()
        val app = application as CareApp
        prefs = app.prefs
        caps = app.caps
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { onBack() }
        })
        if (!prefs.safetyAccepted) showSafety(first = true) else showMenu()
    }

    fun setScreen(name: String, view: View) {
        stopGameIfAny()
        handler.removeCallbacksAndMessages(null)
        screen = name
        applyPortrait()
        applySafeInsets(view)
        setContentView(view)
    }

    /** Portrait outside matches (menus, lobby, loadout, settings, enrollment, results). */
    fun applyPortrait() {
        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        setCutoutMode(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT)
    }

    /** Landscape only during a match, both landscape directions. */
    fun applyMatchLandscape() {
        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        setCutoutMode(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES)
    }

    private fun setCutoutMode(mode: Int) {
        val attrs = window.attributes
        if (attrs.layoutInDisplayCutoutMode != mode) {
            attrs.layoutInDisplayCutoutMode = mode
            window.attributes = attrs
        }
    }

    /** Pad a root view by system-bar/cutout insets so controls are never hidden. */
    fun applySafeInsets(view: View) {
        view.setOnApplyWindowInsetsListener { v, insets ->
            val cutout = insets.displayCutout
            val left = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
            val top = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
            val right = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
            val bottom = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
            v.setPadding(left, top, right, bottom)
            insets
        }
        view.requestApplyInsets()
    }

    private fun stopGameIfAny() { game?.stop(); game = null }

    private fun onBack() {
        when (screen) {
            "menu" -> finish()
            "game" -> game?.confirmExit()
            "lobby", "results" -> confirmLeave()
            "join", "create" -> showPlay()
            "facecapture" -> stopFaceCapture()
            "bodycapture" -> stopBodyCapture()
            "facesetup" -> showLobby()
            else -> showMenu()
        }
    }

    fun confirmLeave() {
        AlertDialog.Builder(this).setTitle("Leave match?")
            .setPositiveButton("Leave") { _, _ -> leaveMatch() }
            .setNegativeButton("Stay", null).show()
    }

    /** Stops overlays, releases the camera and sockets, returns to the menu. */
    fun leaveMatch() {
        stopGameIfAny()
        val s = session
        session = null
        faceService.purge("left match")
        if (s != null) Thread { try { s.shutdown() } catch (_: Exception) {} }.start()
        showMenu()
    }

    override fun onStop() {
        super.onStop()
        // Camera must never keep running in the background: leaving the app during play ends the local camera use.
        if (screen == "game") { game?.stop() }
        if (screen == "facecapture") stopFaceCapture()
        if (screen == "bodycapture") stopBodyCapture() // camera never stays on in the background
    }

    override fun onStart() {
        super.onStart()
        if (screen == "game") { val g = game; if (g != null) g.start() }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopGameIfAny()
        if (isFinishing) faceService.purge("app closed")
        val s = session
        session = null
        if (s != null && isFinishing) Thread { try { s.shutdown() } catch (_: Exception) {} }.start()
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ permissions

    fun hasCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Camera is the only permission gameplay needs. */
    fun ensureCamera(onGranted: () -> Unit) {
        if (hasCamera()) { onGranted(); return }
        pendingCamera = onGranted
        requestPermissions(arrayOf(Manifest.permission.CAMERA), 100)
    }

    fun requestCameraOnly() { requestPermissions(arrayOf(Manifest.permission.CAMERA), 102) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) {
            val cb = pendingCamera
            pendingCamera = null
            if (hasCamera()) cb?.invoke()
            else AlertDialog.Builder(this).setTitle("Camera permission needed")
                .setMessage("CARE is an augmented-reality game: the live camera is the battlefield. Without camera permission you can still use menus, but not play. Camera frames are processed on this phone only and never uploaded.")
                .setPositiveButton("OK", null).show()
        } else if (requestCode == 102) {
            if (screen == "device") showDeviceCheck()
        }
    }

    fun startGame() {
        val link = session?.link ?: return showMenu()
        ensureCamera {
            session?.stopAnnouncing()
            val g = GameScreen(this, link)
            stopGameIfAny()
            handler.removeCallbacksAndMessages(null)
            screen = "game"
            game = g
            // Landscape begins only when the match screen opens (Start Match).
            applyMatchLandscape()
            applySafeInsets(g.root)
            setContentView(g.root)
            g.start()
        }
    }

    fun showResults(hostLost: Boolean) {
        val s = session ?: return showMenu()
        stopGameIfAny()
        applyPortrait() // results are a portrait screen
        buildResults(s, hostLost)
    }
}
