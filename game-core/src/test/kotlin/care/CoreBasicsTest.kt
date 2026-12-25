package care

import care.core.*
import org.junit.Assert.*
import org.junit.Test

class CoreBasicsTest {
    @Test fun messageRoundTripWithSpecialCharacters() {
        val m = Message.of("T", "name" to "A|B=C%D\nE\rF", "n" to 5, "ok" to true, "x" to 1.23456)
        val d = Message.decode(m.encode())!!
        assertEquals("A|B=C%D\nE\rF", d.str("name"))
        assertEquals(5, d.int("n")); assertTrue(d.bool("ok")); assertEquals(1.235, d.dbl("x"), 1e-9)
        assertFalse(m.encode().contains('\n'))
    }

    @Test fun malformedMessagesAreRejectedNotThrown() {
        assertNull(Message.decode(""))
        assertNull(Message.decode("TYPE|novalue"))
        assertNull(Message.decode("TYPE|a=%ZZ"))
        assertNull(Message.decode("TYPE|a=%2"))
        assertNull(Message.decode("x".repeat(Proto.MAX_LINE + 1)))
        assertNull(Message.decode("|a=b"))
    }

    @Test fun weaponDamageFallsOffWithDistanceAndZeroBeyondRange() {
        val rifle = WeaponCatalog.get("rifle")
        assertEquals(30, rifle.damageAt(0.0)); assertEquals(30, rifle.damageAt(40.0))
        assertEquals(24, rifle.damageAt(60.0)); assertEquals(18, rifle.damageAt(80.0))
        assertEquals(0, rifle.damageAt(80.1)); assertEquals(0, rifle.damageAt(-1.0))
        val sniper = WeaponCatalog.get("sniper")
        assertEquals(100, sniper.damageAt(100.0)); assertEquals(70, sniper.damageAt(150.0)); assertEquals(0, sniper.damageAt(151.0))
        val shotgun = WeaponCatalog.get("shotgun")
        assertEquals(90, shotgun.damageAt(2.0)); assertTrue(shotgun.damageAt(19.0) < 20); assertEquals(0, shotgun.damageAt(21.0))
        var prev = Int.MAX_VALUE
        for (d in 0..150) { val x = sniper.damageAt(d.toDouble()); assertTrue(x <= prev); prev = x }
    }

    @Test fun specWeaponValuesArePresent() {
        val w = WeaponCatalog.byId()
        assertEquals(150.0, w["sniper"]!!.maxRange, 0.0); assertEquals(100, w["sniper"]!!.damage); assertEquals(5, w["sniper"]!!.magazine)
        assertEquals(80.0, w["rifle"]!!.maxRange, 0.0); assertEquals(30, w["rifle"]!!.damage); assertEquals(30, w["rifle"]!!.magazine)
        assertEquals(25.0, w["pistol"]!!.maxRange, 0.0); assertEquals(20, w["pistol"]!!.damage); assertEquals(12, w["pistol"]!!.magazine)
        assertEquals(20.0, w["shotgun"]!!.maxRange, 0.0); assertEquals(90, w["shotgun"]!!.damage); assertEquals(6, w["shotgun"]!!.magazine)
    }

    @Test fun weaponConfigIsDataDriven() {
        assertEquals(WeaponCatalog.defaults, WeaponCatalog.parse(WeaponCatalog.toConfigText()))
        try {
            assertFalse(WeaponCatalog.load("garbage\n#x"))
            assertTrue(WeaponCatalog.load(WeaponCatalog.toConfigText().replace("rifle|AR-9 Pulse|80.0|30", "rifle|AR-9 Pulse|80.0|40")))
            assertEquals(40, WeaponCatalog.get("rifle").damage)
        } finally { WeaponCatalog.resetToDefaults() }
        assertEquals(30, WeaponCatalog.get("rifle").damage)
    }
}
