package care.core

/**
 * Milestone L per-weapon presentation profiles.
 *
 * These values drive original CARE animation, recoil, effects and sound timing.
 * They are inspired by the fast, physical feel of modern AR shooters, but no
 * commercial game's animation data, models or audio are copied.
 */
data class WeaponAnimationProfile(
    val weaponId: String,
    /** Backward kick in metres at peak recoil. */
    val kickBack: Float,
    /** Muzzle rise in degrees at peak recoil. */
    val muzzleRiseDeg: Float,
    /** Sideways recoil in degrees; sign alternates in a deterministic pattern. */
    val lateralDeg: Float,
    /** Roll in degrees at peak recoil. */
    val rollDeg: Float,
    /** Time for the main recoil spring to recover. */
    val recoveryMs: Long,
    /** Moving action type: bolt, slide, pump or charging handle. */
    val action: String,
    /** Action cycle duration after a shot. */
    val actionMs: Long,
    /** ADS transition duration. */
    val adsMs: Long,
    /** Draw/equip duration. */
    val drawMs: Long,
    /** Holster/switch-away duration. */
    val holsterMs: Long,
    /** Tracer colour as ARGB. */
    val tracerColor: Int,
    /** Laser colour as ARGB. */
    val laserColor: Int,
    val swayAmp: Float = 1f,
    val scopeSwayAmp: Float = 1f,
    val turnLag: Float = 1f,
    val lowAmmoFraction: Float = 0.25f
)

object WeaponAnimations {
    val rifle = WeaponAnimationProfile(
        "rifle", 0.035f, 3.8f, 0.85f, 1.4f, 240, "charging", 150, 190, 420, 260,
        0xFF35F2FF.toInt(), 0xFF53FF7A.toInt()
    )
    val sniper = WeaponAnimationProfile(
        "sniper", 0.085f, 8.5f, 1.5f, 3.2f, 720, "bolt", 780, 300, 620, 380,
        0xFFB78CFF.toInt(), 0xFF53FF7A.toInt()
    )
    val pistol = WeaponAnimationProfile(
        "pistol", 0.030f, 5.2f, 1.1f, 2.0f, 280, "slide", 170, 150, 320, 210,
        0xFFFFB03A.toInt(), 0xFFFF4D4D.toInt()
    )
    val shotgun = WeaponAnimationProfile(
        "shotgun", 0.075f, 7.4f, 1.8f, 3.8f, 620, "pump", 520, 240, 540, 340,
        0xFFFF7A2A.toInt(), 0xFFFF4D4D.toInt()
    )

    val families: List<WeaponAnimationProfile> = listOf(rifle, sniper, pistol, shotgun)
    private fun variant(id: String, base: WeaponAnimationProfile, kick: Float, rise: Float, rec: Long, ads: Long, draw: Long, sway: Float, lag: Float) =
        base.copy(weaponId = id, kickBack = base.kickBack * kick, muzzleRiseDeg = base.muzzleRiseDeg * rise,
            recoveryMs = rec, adsMs = ads, drawMs = draw, swayAmp = sway, scopeSwayAmp = sway, turnLag = lag)
    val all: List<WeaponAnimationProfile> = listOf(
        variant("pistol", pistol, 0.9f, 0.92f, 250, 140, 300, 0.85f, 0.8f),
        variant("pistol_heavy", pistol, 1.45f, 1.25f, 390, 175, 360, 1.05f, 1.0f),
        variant("smg_rapid", rifle, 0.62f, 0.72f, 170, 145, 330, 0.9f, 0.85f),
        variant("smg_stable", rifle, 0.72f, 0.78f, 190, 160, 360, 0.72f, 0.9f),
        variant("rifle", rifle, 1f, 1f, 240, 190, 420, 1f, 1f),
        variant("rifle_burst", rifle, 0.92f, 0.95f, 230, 180, 410, 0.95f, 0.98f),
        variant("rifle_heavy", rifle, 1.28f, 1.18f, 320, 225, 500, 1.12f, 1.18f),
        variant("marksman", sniper, 0.72f, 0.78f, 520, 250, 540, 1.15f, 1.25f),
        variant("sniper", sniper, 1f, 1f, 720, 300, 620, 1.35f, 1.45f),
        variant("shotgun", shotgun, 1f, 1f, 620, 240, 540, 1.1f, 1.2f),
        variant("shotgun_auto", shotgun, 0.78f, 0.82f, 430, 215, 500, 1.02f, 1.12f),
        variant("lmg", rifle, 0.88f, 0.9f, 280, 260, 650, 1.25f, 1.4f)
    )
    fun get(weaponId: String): WeaponAnimationProfile = all.firstOrNull { it.weaponId == weaponId } ?: families.firstOrNull { it.weaponId == WeaponCatalog.get(weaponId).family } ?: rifle
    fun isLowAmmo(ammo: Int, magazine: Int, weaponId: String): Boolean =
        magazine > 0 && ammo in 1..maxOf(1, (magazine * get(weaponId).lowAmmoFraction).toInt())

    /** Smoothstep easing used by reload/draw/ADS phase animation. */
    fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** 0..1 pulse inside a phase window, with smooth entry and exit. */
    fun phase(progress: Float, start: Float, end: Float): Float {
        if (end <= start) return 0f
        val mid = (start + end) / 2f
        return if (progress <= mid) smooth((progress - start) / (mid - start))
        else 1f - smooth((progress - mid) / (end - mid))
    }
}
