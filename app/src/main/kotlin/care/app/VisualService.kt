package care.app

import android.content.Context
import care.core.IdMode
import care.core.MatchView
import care.visual.AppearanceBank
import care.visual.AppearanceDescriptor
import care.visual.RegistrationView

/**
 * Owns current-match visual registrations and the shared RTMO pose engine.
 * Registrations are memory-only appearance descriptors: no photo, no facial data,
 * nothing written to disk and nothing sent to other phones. They are deleted when
 * consent is withdrawn, when the player leaves, at match end, or on app close.
 */
class VisualService(private val ctx: Context) {
    val bank = AppearanceBank()
    private var engine: VisualPoseEngine? = null
    private var engineRefs = 0
    var matchCode: String = ""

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
            if (!bank.isEmpty()) purge("not visual mode")
            return
        }
        val allowed = view.players.filter { it.visualConsent && it.connected }.map { it.id }.toSet()
        val removed = bank.retainOnly(allowed)
        if (removed.isNotEmpty()) Diag.log("visual", "consent withdrawn/removed for $removed: registrations deleted")
    }

    fun register(playerId: Int, view: RegistrationView, descriptor: AppearanceDescriptor, viewMatch: MatchView?): Boolean {
        val p = viewMatch?.player(playerId) ?: return false
        if (!p.visualConsent || !p.connected) return false
        bank.put(playerId, view, descriptor)
        Diag.log("visual", "registered player $playerId view ${view.name}")
        return true
    }

    fun delete(playerId: Int) { bank.delete(playerId) }

    fun purge(reason: String) {
        if (!bank.isEmpty()) Diag.log("visual", "registrations deleted: $reason")
        bank.clear()
    }
}
