package care
import care.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random
class SoloQTest {
  private fun running(): SoloEngine { val e=SoloEngine(SoloDifficulty.NORMAL, Random(7), 10); e.start(0,0.0); e.tick(3000,0.0); e.tick(3100,0.0); return e }
  @Test fun wavesAndBoss() { val e=SoloEngine(); assertTrue(e.waveComposition(1).isNotEmpty()); assertEquals(SkybotKind.BOSS,e.waveComposition(5).first()); assertTrue(e.waveComposition(4).size>e.waveComposition(1).size) }
  @Test fun shootKillScorePowerup() { val e=running(); val d=e.skybots.first(); d.hp=1; val h=e.shoot(3200,d.heading,d.elevation,WeaponCatalog.get("rifle")); assertNotNull(h); assertTrue(h!!.killed); assertEquals(1,e.kills); assertTrue(e.score>0) }
  @Test fun personBlockStopsShootingAndDamage() { val e=running(); e.personBlock=true; val d=e.skybots.first(); assertNull(e.shoot(3200,d.heading,d.elevation,WeaponCatalog.get("rifle"))); assertEquals(0,e.tick(9000,0.0)); assertEquals(500,e.hp) }
  @Test fun gearAndRewards() { val e=running(); val d=e.skybots.first(); assertTrue(e.gear(3200,"flash",d.heading,d.elevation)>0); e.applyPowerup(3200,SoloPowerup.SHIELD); assertEquals(50,e.shield); assertTrue(e.rewards().first>=0) }
  @Test fun difficultyScales() { assertTrue(SoloDifficulty.HARD.hpMul>SoloDifficulty.EASY.hpMul); assertTrue(SoloEngine(SoloDifficulty.HARD).waveComposition(2).size>SoloEngine(SoloDifficulty.EASY).waveComposition(2).size) }
}
