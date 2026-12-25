package care.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Milestone P original CARE experience systems: attachments, gear, progression, podium, throw arc. */
data class AttachmentDef(val id: String, val slot: String, val name: String, val note: String, val zoom: Float = 1f, val adsSpeed: Float = 1f,
    val recoilMul: Float = 1f, val swayMul: Float = 1f, val flashMul: Float = 1f, val drawMul: Float = 1f, val reloadPresentationMul: Float = 1f)
object AttachmentCatalog {
    val all = listOf(
        AttachmentDef("optic_holo", "Optic", "Holo Sight", "Clear 1x sight picture", 1f, 1.05f),
        AttachmentDef("optic_2x", "Optic", "Ranger 2x", "2x AIM magnification", 2f, 1f),
        AttachmentDef("optic_4x", "Optic", "Marksman 4x", "4x AIM magnification", 4f, 0.92f),
        AttachmentDef("optic_6x", "Optic", "Longview 6x", "6x AIM magnification", 6f, 0.85f),
        AttachmentDef("muzzle_brake", "Muzzle", "Pulse Brake", "Visible brake • recoil -18%", recoilMul = 0.82f, flashMul = 0.9f),
        AttachmentDef("muzzle_flash", "Muzzle", "Flash Guard", "Visible guard • flash -55%", recoilMul = 0.96f, flashMul = 0.45f),
        AttachmentDef("mag_fast", "Magazine", "Fast Cell", "Slim cell • snappier reload motion", reloadPresentationMul = 0.88f),
        AttachmentDef("mag_ext", "Magazine", "Extended Cell", "Long visible cell • steadier hold", swayMul = 0.94f, reloadPresentationMul = 1.08f),
        AttachmentDef("grip_slim", "Grip", "Slim Grip", "Angled grip • faster AIM settle", 1f, 1.18f, swayMul = 1.04f),
        AttachmentDef("grip_stable", "Grip", "Stable Grip", "Vertical grip • steadier hold", 1f, 0.98f, recoilMul = 0.92f, swayMul = 0.78f),
        AttachmentDef("stock_light", "Stock", "Light Stock", "Skeleton stock • quicker draw", drawMul = 0.82f, swayMul = 1.05f),
        AttachmentDef("laser_cyan", "Tactical", "Cyan Laser", "Visible laser module + beam", swayMul = 0.96f),
        AttachmentDef("muzzle_suppressor", "Muzzle", "Quiet Shroud", "Long shroud • flash -75%, calmer kick", recoilMul = 0.88f, flashMul = 0.25f),
        AttachmentDef("stock_heavy", "Stock", "Brace Stock", "Solid brace • recoil -12%, steadier scope", recoilMul = 0.88f, swayMul = 0.82f, drawMul = 1.12f),
        AttachmentDef("tactical_light", "Tactical", "Spot Lamp", "Visible lamp module", swayMul = 1.02f)
    )
    fun get(id: String) = all.firstOrNull { it.id == id } ?: all.first()
    fun bySlot(slot: String) = all.filter { it.slot == slot }
    val slots = listOf("Optic", "Muzzle", "Magazine", "Grip", "Stock", "Tactical")
}
object Progression {
    fun xpFor(kills: Int, assists: Int, won: Boolean) = max(0, kills) * 100 + max(0, assists) * 40 + if (won) 150 else 0
    fun levelForXp(xp: Int): Int { var level = 1; var need = 300; var left = max(0, xp); while (left >= need && level < 50) { left -= need; level++; need += 120 }; return level }
    fun title(level: Int) = when { level >= 30 -> "Arena Legend"; level >= 20 -> "Veteran"; level >= 12 -> "Sharpshooter"; level >= 6 -> "Contender"; level >= 3 -> "Rookie+"; else -> "Rookie" }
    fun coinsFor(kills: Int, won: Boolean) = 20 + max(0, kills) * 8 + if (won) 30 else 0
}
object Podium {
    fun ranked(players: List<PlayerView>) = players.sortedWith(compareByDescending<PlayerView> { it.kills }.thenBy { it.deaths }.thenByDescending { it.assists }.thenBy { it.name })
    fun top3(players: List<PlayerView>) = ranked(players).take(3)
}
object ThrowArc {
    /** Normalized throw animation: x forward 0..1, y height 0..1, scale shrink. */
    fun point(t: Float): Triple<Float, Float, Float> { val c = t.coerceIn(0f, 1f); return Triple(c, sin(c * Math.PI).toFloat(), 1f - 0.55f * c) }
    fun fuseProgress(elapsedMs: Long, fuseMs: Long) = if (fuseMs <= 0) 1f else min(1f, max(0f, elapsedMs.toFloat() / fuseMs))
}

object AttachmentEffects {
    fun combined(ids: Collection<String>): AttachmentDef {
        val list = ids.map { AttachmentCatalog.get(it) }
        return AttachmentDef("combined", "All", "Combined", "Combined Gunsmith effects",
            zoom = list.maxOfOrNull { it.zoom } ?: 1f,
            adsSpeed = list.fold(1f) { a, b -> a * b.adsSpeed },
            recoilMul = list.fold(1f) { a, b -> a * b.recoilMul },
            swayMul = list.fold(1f) { a, b -> a * b.swayMul },
            flashMul = list.fold(1f) { a, b -> a * b.flashMul },
            drawMul = list.fold(1f) { a, b -> a * b.drawMul },
            reloadPresentationMul = list.fold(1f) { a, b -> a * b.reloadPresentationMul })
    }
}
