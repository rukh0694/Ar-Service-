package care

import care.core.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class AssetConsistencyTest {
    private fun asset(name: String): File? =
        listOf("../app/src/main/assets/$name", "app/src/main/assets/$name").map { File(it) }.firstOrNull { it.exists() }

    @Test fun shippedWeaponConfigMatchesBuiltInDefaults() {
        val f = asset("weapons.cfg"); assumeTrue("assets not reachable from test cwd", f != null)
        assertEquals(WeaponCatalog.defaults, WeaponCatalog.parse(f!!.readText()))
    }

    @Test fun featureStatusFileIsWellFormed() {
        val f = asset("feature_status.txt"); assumeTrue(f != null)
        val rows = f!!.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(rows.size > 20)
        for (r in rows) { val p = r.split('|'); assertTrue(r, p.size == 4 && p[0] in setOf("TESTED", "DEVICE", "PARTIAL", "SIM", "NONE")) }
    }

    @Test fun twentyFourMarkerImagesShip() {
        val dir = asset("markers") ?: run { assumeTrue(false); return }
        for (i in 0 until 24) assertTrue("marker $i", File(dir, "marker_%02d.png".format(i)).length() > 1000)
    }

    @Test fun modelChecksumsAgreeBetweenAppScriptAndDocs() {
        val files = listOf("../app/src/main/kotlin/care/app/FaceEngine.kt", "../tools/fetch_models.sh", "../docs/MODELS.md").map { File(it) }
        assumeTrue(files.all { it.exists() })
        for (sha in listOf("8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4", "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79"))
            for (f in files) assertTrue("${f.name} lacks $sha", f.readText().contains(sha))
    }
}
