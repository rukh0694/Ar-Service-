package care

import care.core.WeaponCatalog
import care.core.WeaponModels
import org.junit.Assert.*
import org.junit.Test

class WeaponModelsTest {
    @Test fun everyCatalogWeaponHasA3dModel() {
        for (w in WeaponCatalog.defaults) {
            val m = WeaponModels.get(w.id)
            assertEquals(w.id, m.weaponId); assertEquals(w.family, m.family) // Milestone R distinct variant per blaster
            assertTrue("${w.id} needs maximum-detail parts", m.parts.size >= 180)
            assertTrue(m.partNames.contains("receiver") || m.partNames.contains("slide"))
        }
    }

    @Test fun modelsAreDistinctAndComplete() {
        assertTrue(WeaponModels.sniper.hasOptic)
        assertTrue(WeaponModels.sniper.partNames.contains("scope_tube"))
        assertTrue(WeaponModels.sniper.partNames.contains("bolt_handle"))
        assertTrue(WeaponModels.shotgun.partNames.contains("pump"))
        assertTrue(WeaponModels.rifle.partNames.contains("magazine"))
        assertTrue(WeaponModels.pistol.partNames.contains("slide"))
        val lengths = WeaponModels.all.map { m -> m.parts.maxOf { it.z } - m.parts.minOf { it.z } }
        assertTrue(lengths.distinct().size >= 4); assertEquals(12, WeaponModels.all.size); assertEquals(12, WeaponModels.all.map{it.weaponId}.distinct().size)
    }

    @Test fun partsHavePositiveSizeAndMaterials() {
        for (m in WeaponModels.all) for (p in m.parts) {
            assertTrue(p.sx > 0 && p.sy > 0 && p.sz > 0)
            assertTrue(((p.color ushr 24) and 0xFF) == 0xFF)
        }
        for (m in WeaponModels.all) {
            assertTrue("${m.weaponId} needs gloved hands", m.partNames.any { it.contains("_palm") })
            assertTrue("${m.weaponId} needs sleeves", m.partNames.any { it.contains("_sleeve") && !it.contains("stripe") })
            assertTrue("${m.weaponId} needs emissive detail", m.parts.any { it.material == 4 })
            assertTrue("${m.weaponId} needs micro-geometry", m.partNames.any { it.contains("micro_bolt") })
            assertTrue("${m.weaponId} needs glove detail", m.partNames.any { it.contains("knuckle_sphere") })
            assertTrue("${m.weaponId} muzzle must be forward", m.muzzleZ < -0.15f)
        }
        assertTrue(WeaponModels.sniper.recoil > WeaponModels.rifle.recoil)
        assertTrue(WeaponModels.shotgun.recoil > WeaponModels.pistol.recoil)
    }
}
