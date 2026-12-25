package care
import care.core.*
import org.junit.Assert.*
import org.junit.Test
class ExperiencePTest {
    @Test fun armoryExpandedOriginal() { assertTrue(WeaponCatalog.defaults.size >= 12); assertEquals(WeaponCatalog.defaults.size, WeaponCatalog.defaults.map{it.id}.toSet().size); assertTrue(WeaponCatalog.defaults.all{it.family in setOf("rifle","sniper","pistol","shotgun")}) }
    @Test fun attachmentsAndProgression() { assertTrue(AttachmentCatalog.all.size >= 12); assertEquals(6, AttachmentCatalog.slots.size); assertTrue(Progression.levelForXp(5000) > Progression.levelForXp(100)); assertTrue(Progression.xpFor(3,1,true) > Progression.xpFor(1,0,false)) }
    @Test fun throwArc() { val mid = ThrowArc.point(0.5f); assertTrue(mid.second > 0.9f); assertEquals(0f, ThrowArc.point(0f).second, 0.01f) }
}
