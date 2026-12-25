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

    @Test fun visualModelNameAgreesBetweenAppScriptAndDocs() {
        val files = listOf("../app/src/main/kotlin/care/app/VisualPoseEngine.kt", "../tools/fetch_models.sh", "../docs/MODELS.md").map { File(it) }
        assumeTrue(files.all { it.exists() })
        for (f in files) assertTrue("${f.name} lacks RTMO model name", f.readText().contains("rtmo_m_body7_640.onnx"))
    }

    @Test fun noFaceRecognitionCodeOrModelsRemain() {
        val roots = listOf(File("../app/src/main/kotlin"), File("../game-core/src/main/kotlin"), File("../tools"))
        assumeTrue(roots.all { it.exists() })
        val banned = listOf("YuNet", "SFace", "FaceEngine", "FaceService", "care.face", "face_recognition", "face_detection_yunet")
        for (root in roots) root.walkTopDown().filter { it.isFile }.forEach { f ->
            val text = f.readText()
            for (b in banned) assertFalse("${f.path} still contains $b", text.contains(b))
        }
    }
}
