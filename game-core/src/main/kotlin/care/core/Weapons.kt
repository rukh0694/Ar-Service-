package care.core

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fictional, data-driven game weapons. Values are adjustable game-balance numbers,
 * NOT real firearm specifications. Range is a GAME rule, independent of camera detection range
 * and wireless range.
 */
data class WeaponDef(
    val id: String,
    val name: String,
    val maxRange: Double,
    val damage: Int,
    val magazine: Int,
    val reloadMs: Long,
    val fireIntervalMs: Long,
    /** Fraction of maxRange up to which full damage applies. */
    val falloffStart: Double,
    /** Fraction of damage remaining at maxRange. */
    val minDamageFraction: Double,
    val role: String = "",
    /** Original CARE presentation family: rifle/sniper/pistol/shotgun model+animation set. */
    val family: String = "rifle",
    val rarity: String = "Common",
    /** AIM optic magnification for this blaster (1 = iron/holo sight picture). */
    val opticZoom: Float = 1f,
    val fireMode: String = "Auto"
) {
    fun damageAt(distM: Double): Int {
        if (distM < 0.0 || distM > maxRange) return 0
        val startD = maxRange * falloffStart
        if (distM <= startD) return damage
        val t = (distM - startD) / (maxRange - startD)
        val f = 1.0 - t * (1.0 - minDamageFraction)
        return max(1, (damage * f).roundToInt())
    }
}

object WeaponCatalog {
    val defaults: List<WeaponDef> = listOf(
        // Milestone P original CARE armory (fictional names/stats; no copied game data).
        WeaponDef("pistol", "P-9 Spark", 25.0, 20, 12, 1500, 250, 0.5, 0.5, "Starter sidearm", "pistol", "Common", 1f, "Semi"),
        WeaponDef("pistol_heavy", "P-44 Anvil", 32.0, 34, 8, 1600, 360, 0.55, 0.55, "Heavy pistol", "pistol", "Rare", 1f, "Semi"),
        WeaponDef("smg_rapid", "S-7 Dart", 42.0, 11, 36, 1800, 82, 0.4, 0.45, "Rapid room clearer", "rifle", "Uncommon", 1f, "Auto"),
        WeaponDef("smg_stable", "S-12 Wasp", 48.0, 13, 30, 1900, 105, 0.45, 0.5, "Stable SMG", "rifle", "Rare", 1.5f, "Auto"),
        WeaponDef("rifle", "AR-9 Pulse", 80.0, 30, 30, 2200, 200, 0.5, 0.6, "Balanced rifle", "rifle", "Uncommon", 2f, "Auto"),
        WeaponDef("rifle_burst", "AR-3 Triad", 85.0, 19, 24, 2000, 150, 0.55, 0.6, "Three-round burst feel", "rifle", "Rare", 2f, "Burst"),
        WeaponDef("rifle_heavy", "AR-17 Bastion", 90.0, 31, 24, 2400, 185, 0.55, 0.62, "Hard-hitting rifle", "rifle", "Epic", 3f, "Auto"),
        WeaponDef("marksman", "DM-6 Falcon", 120.0, 52, 10, 2600, 520, 0.7, 0.68, "Marksman", "sniper", "Epic", 4f, "Semi"),
        WeaponDef("sniper", "LR-12 Longshot", 150.0, 100, 5, 3000, 1500, 0.8, 0.7, "Precision sniper", "sniper", "Legendary", 6f, "Bolt"),
        WeaponDef("shotgun", "SG-7 Breach", 20.0, 90, 6, 3000, 900, 0.15, 0.1, "Close-range pump", "shotgun", "Rare", 1f, "Pump"),
        WeaponDef("shotgun_auto", "SG-9 Cyclone", 24.0, 46, 8, 2700, 430, 0.2, 0.12, "Fast shotgun", "shotgun", "Epic", 1f, "Auto"),
        WeaponDef("lmg", "LM-46 Rampart", 75.0, 15, 46, 3600, 95, 0.45, 0.55, "Sustained LMG", "rifle", "Legendary", 2f, "Auto")
    )

    @Volatile
    var all: List<WeaponDef> = defaults
        private set

    fun byId(): Map<String, WeaponDef> = all.associateBy { it.id }
    fun get(id: String): WeaponDef = byId()[id] ?: byId()["rifle"] ?: all.first()

    const val SIDEARM_ID = "pistol"
    const val DEFAULT_PRIMARY = "rifle"

    /** Replace the catalog (used to load assets/weapons.cfg). Invalid text leaves the catalog unchanged. */
    fun load(text: String): Boolean {
        val parsed = parse(text)
        if (parsed.isEmpty() || parsed.none { it.id == SIDEARM_ID } || parsed.none { it.id == DEFAULT_PRIMARY }) return false
        all = parsed
        return true
    }

    fun resetToDefaults() { all = defaults }

    /** Format: id|name|maxRange|damage|magazine|reloadMs|fireIntervalMs|falloffStart|minDamageFraction|role  ('#' comments) */
    fun parse(text: String): List<WeaponDef> {
        val out = ArrayList<WeaponDef>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val p = line.split('|')
            if (p.size < 9) continue
            try {
                val w = WeaponDef(
                    p[0].trim(), p[1].trim(), p[2].trim().toDouble(), p[3].trim().toInt(), p[4].trim().toInt(),
                    p[5].trim().toLong(), p[6].trim().toLong(), p[7].trim().toDouble(), p[8].trim().toDouble(),
                    if (p.size > 9) p[9].trim() else "",
                    if (p.size > 10) p[10].trim() else "rifle",
                    if (p.size > 11) p[11].trim() else "Common",
                    if (p.size > 12) p[12].trim().toFloatOrNull() ?: 1f else 1f,
                    if (p.size > 13) p[13].trim() else "Auto"
                )
                if (w.maxRange > 0 && w.damage > 0 && w.magazine > 0 && w.reloadMs >= 0 && w.fireIntervalMs > 0 &&
                    w.falloffStart in 0.0..0.999 && w.minDamageFraction in 0.0..1.0
                ) out.add(w)
            } catch (_: NumberFormatException) {
            }
        }
        return out
    }

    fun toConfigText(list: List<WeaponDef> = defaults): String {
        val sb = StringBuilder("# id|name|maxRange(m)|damage|magazine|reloadMs|fireIntervalMs|falloffStart|minDamageFraction|role\n")
        sb.append("# Fictional game values - NOT real firearm specifications.\n")
        for (w in list) {
            sb.append("${w.id}|${w.name}|${w.maxRange}|${w.damage}|${w.magazine}|${w.reloadMs}|${w.fireIntervalMs}|${w.falloffStart}|${w.minDamageFraction}|${w.role}|${w.family}|${w.rarity}|${w.opticZoom}|${w.fireMode}\n")
        }
        return sb.toString()
    }
}
