package care.app

import android.content.Context
import care.core.IdMode
import care.core.MatchView
import care.visual.AppearanceBank
import care.visual.AppearanceDescriptor
import care.visual.RegistrationView
import care.visual.SelfEnrollment

/**
 * Owns current-match visual registrations and the shared RTMO pose engine.
 * Registrations are memory-only appearance descriptors: no photo, no facial data,
 * nothing written to disk. Milestone S self-enrollment shares only numeric descriptors
 * with match players through the host after explicit consent. They are deleted when
 * consent is withdrawn, when the player leaves, at match end, or on app close.
 */
class VisualService(private val ctx: Context) {
    val bank = AppearanceBank()
    private var engine: VisualPoseEngine? = null
    private var engineRefs = 0
    var matchCode: String = ""
    /** Own captured views before packaging; memory-only. */
    val ownViews = LinkedHashMap<RegistrationView, AppearanceDescriptor>()
    var ownProfilePackage: String = ""
        private set
    private val importedChecksums = HashMap<Int, String>()

    @Synchronized fun acquireEngine(): VisualPoseEngine {
        val e = engine ?: try { VisualPoseEngine(ctx) } catch (t: Throwable) {
            Diag.log("visual", "engine creation failed safely: ${t.message}")
            VisualPoseEngine(ctx, failed = true)
        }.also { engine = it }
        engineRefs++
        return e
    }

    @Synchronized fun releaseEngine() {
        engineRefs = maxOf(0, engineRefs - 1)
        if (engineRefs == 0) { engine?.release(); engine = null }
    }

    /** Only consenting players in a Visual ID match may remain registered. */
    fun syncConsent(view: MatchView?) {
        if (view == null || view.settings.idMode != IdMode.VISUAL) {
            purge("not visual mode")
            return
        }
        val allowed = view.players.filter { it.visualConsent && it.connected }.map { it.id }.toSet()
        val removed = bank.retainOnly(allowed)
        removed.forEach { importedChecksums.remove(it) }
        if (removed.isNotEmpty()) Diag.log("visual", "consent withdrawn/removed for $removed: registrations deleted")
    }

    fun register(playerId: Int, view: RegistrationView, descriptor: AppearanceDescriptor, viewMatch: MatchView?): Boolean {
        val p = viewMatch?.player(playerId) ?: return false
        if (!p.visualConsent || !p.connected) return false
        bank.put(playerId, view, descriptor)
        Diag.log("visual", "registered player $playerId view ${view.name}")
        return true
    }

    fun delete(playerId: Int) { bank.delete(playerId); importedChecksums.remove(playerId) }

    fun putOwnView(view: RegistrationView, descriptor: AppearanceDescriptor) {
        ownViews[view] = descriptor
        ownProfilePackage = ""
    }

    fun buildOwnProfile(playerId: Int, consent: Boolean): String? {
        val pkg = SelfEnrollment.create(playerId, matchCode, consent, ownViews.entries.map { it.key to it.value }, System.currentTimeMillis())
        ownProfilePackage = pkg ?: ""
        return pkg
    }

    /** Import host-distributed self-profiles. Invalid/expired/non-consenting packages are rejected and purged. */
    fun syncProfiles(profiles: Map<Int, String>, view: MatchView?) {
        if (view == null || view.settings.idMode != IdMode.VISUAL) {
            if (importedChecksums.isNotEmpty()) purge("not visual mode")
            return
        }
        val now = System.currentTimeMillis()
        val validIds = HashSet<Int>()
        for ((id, pkg) in profiles) {
            val player = view.player(id)
            val profile = SelfEnrollment.decode(pkg)
            if (player == null || !player.connected || !player.visualConsent || profile == null ||
                profile.playerId != id || !profile.isUsable(now, matchCode)) {
                delete(id)
                continue
            }
            validIds.add(id)
            if (importedChecksums[id] == profile.checksum) continue
            bank.delete(id)
            for ((registrationView, descriptor) in profile.views) bank.put(id, registrationView, descriptor)
            importedChecksums[id] = profile.checksum
            Diag.log("visual", "imported self-enrollment profile player $id views=${profile.viewCount}")
        }
        for (id in importedChecksums.keys.toList()) if (id !in validIds) delete(id)
    }

    fun importedProfileIds(): Set<Int> = importedChecksums.keys.toSet()

    fun clearOwn() { ownViews.clear(); ownProfilePackage = "" }

    fun purge(reason: String) {
        if (!bank.isEmpty()) Diag.log("visual", "registrations deleted: $reason")
        bank.clear()
        ownViews.clear()
        ownProfilePackage = ""
        importedChecksums.clear()
    }
}
