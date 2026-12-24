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
    val role: String = ""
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
        WeaponDef("sniper", "Sniper", 150.0, 100, 5, 3000, 1500, 0.8, 0.7, "Long range; slow fire"),
        WeaponDef("rifle", "Rifle", 80.0, 30, 30, 2200, 200, 0.5, 0.6, "Balanced"),
        WeaponDef("pistol", "Pistol", 25.0, 20, 12, 1500, 250, 0.5, 0.5, "Quick backup"),
        WeaponDef("shotgun", "Shotgun", 20.0, 90, 6, 3000, 900, 0.15, 0.1, "High close-range damage")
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
                    if (p.size > 9) p[9].trim() else ""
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
            sb.append("${w.id}|${w.name}|${w.maxRange}|${w.damage}|${w.magazine}|${w.reloadMs}|${w.fireIntervalMs}|${w.falloffStart}|${w.minDamageFraction}|${w.role}\n")
        }
        return sb.toString()
    }
}
