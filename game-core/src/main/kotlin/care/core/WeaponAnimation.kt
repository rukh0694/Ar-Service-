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
    val laserColor: Int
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

    val all: List<WeaponAnimationProfile> = listOf(rifle, sniper, pistol, shotgun)
    fun get(weaponId: String): WeaponAnimationProfile = all.firstOrNull { it.weaponId == weaponId } ?: all.firstOrNull { it.weaponId == WeaponCatalog.get(weaponId).family } ?: rifle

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
