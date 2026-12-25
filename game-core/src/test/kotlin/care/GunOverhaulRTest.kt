package care
import care.core.*
import org.junit.Assert.*
import org.junit.Test
class GunOverhaulRTest {
 @Test fun allTwelveDistinctModelsAndProfiles(){
  assertEquals(12, WeaponModels.all.map{it.weaponId}.distinct().size)
  assertEquals(12, WeaponAnimations.all.map{it.weaponId}.distinct().size)
  for(w in WeaponCatalog.defaults){ val m=WeaponModels.get(w.id); assertTrue(m.parts.size>=180); assertTrue(m.partNames.any{it.contains("_nameplate_")}); assertTrue(m.partNames.any{it.contains("_palm")}) }
 }
 @Test fun attachmentsVisibleAndEffects(){
  val m=WeaponModels.get("rifle", listOf("optic_6x","muzzle_suppressor","mag_ext","grip_stable","stock_heavy","laser_cyan"))
  for(n in listOf("att_scope6_tube","att_suppressor","att_magazine_extended","att_grip_stable","att_stock_heavy","att_laser_module")) assertTrue(n, m.partNames.contains(n))
  val fx=AttachmentEffects.combined(listOf("muzzle_suppressor","grip_stable","stock_heavy"))
  assertTrue(fx.recoilMul<0.75f); assertTrue(fx.flashMul<0.3f); assertTrue(fx.swayMul<0.7f)
 }
 @Test fun lowAmmoAndRecoilOrdering(){
  assertTrue(WeaponAnimations.isLowAmmo(3,30,"rifle")); assertFalse(WeaponAnimations.isLowAmmo(20,30,"rifle")); assertFalse(WeaponAnimations.isLowAmmo(0,30,"rifle"))
  assertTrue(WeaponAnimations.get("sniper").kickBack>WeaponAnimations.get("marksman").kickBack)
  assertTrue(WeaponAnimations.get("smg_rapid").recoveryMs<WeaponAnimations.get("rifle").recoveryMs)
  assertTrue(WeaponAnimations.get("lmg").turnLag>WeaponAnimations.get("pistol").turnLag)
 }
}
