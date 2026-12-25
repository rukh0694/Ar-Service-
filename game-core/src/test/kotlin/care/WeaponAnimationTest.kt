package care

import care.core.WeaponAnimations
import care.core.WeaponCatalog
import org.junit.Assert.*
import org.junit.Test

class WeaponAnimationTest {
    @Test fun everyWeaponHasDistinctAnimationProfile() {
        for (w in WeaponCatalog.defaults) {
            val p = WeaponAnimations.get(w.id)
            assertEquals(w.id, p.weaponId) // Milestone R per-blaster profiles
            assertTrue(p.kickBack > 0f)
            assertTrue(p.muzzleRiseDeg > 0f)
            assertTrue(p.recoveryMs > 0)
            assertTrue(p.actionMs > 0)
        }
        assertEquals(12, WeaponAnimations.all.size); assertEquals(4, WeaponAnimations.all.map { it.action }.distinct().size)
        assertEquals(4, WeaponAnimations.all.map { it.tracerColor }.distinct().size)
    }

    @Test fun recoilOrderingFeelsDifferentPerWeapon() {
        assertTrue(WeaponAnimations.sniper.kickBack > WeaponAnimations.shotgun.kickBack)
        assertTrue(WeaponAnimations.shotgun.kickBack > WeaponAnimations.rifle.kickBack)
        assertTrue(WeaponAnimations.pistol.muzzleRiseDeg > WeaponAnimations.rifle.muzzleRiseDeg)
        assertTrue(WeaponAnimations.sniper.recoveryMs > WeaponAnimations.rifle.recoveryMs)
    }

    @Test fun phaseEasingIsBounded() {
        assertEquals(0f, WeaponAnimations.phase(0f, 0.2f, 0.8f), 0.001f)
        assertEquals(1f, WeaponAnimations.phase(0.5f, 0.2f, 0.8f), 0.001f)
        assertEquals(0f, WeaponAnimations.phase(1f, 0.2f, 0.8f), 0.001f)
    }
}
