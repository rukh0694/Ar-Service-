package care.app

import android.app.Application
import care.core.WeaponCatalog

class CareApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var caps: DeviceCaps
        private set
    lateinit var faceService: FaceService
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        caps = DeviceProfile.probe(this)
        if (!prefs.graphicsMApplied) {
            // Milestone M maximum-graphics direction: switch existing installs to MAX once.
            // Lower profiles remain in Settings for anyone who wants them, but lag/heat are
            // no longer treated as reasons to hold graphics back by default.
            prefs.graphics = Profile.MAXIMUM.id
            prefs.graphicsKApplied = true
            prefs.graphicsMApplied = true
        } else if (Profile.fromId(prefs.graphics) == null) prefs.graphics = Profile.MAXIMUM.id
        // Weapons are data-driven: assets/weapons.cfg overrides the built-in defaults if it parses.
        try {
            val txt = assets.open("weapons.cfg").bufferedReader().use { it.readText() }
            if (!WeaponCatalog.load(txt)) Diag.log("weapons", "weapons.cfg invalid, using built-in defaults")
        } catch (e: Exception) {
            Diag.log("weapons", "weapons.cfg unreadable: ${e.message}")
        }
        faceService = FaceService(this)
        faceService.purgeStale() // privacy: stale face templates never survive an app start
        Diag.log("app", "started on ${caps.model}, profile ${prefs.graphics}")
    }
}
