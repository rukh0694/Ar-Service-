package care.app

import android.content.Context

class Feature(val status: String, val area: String, val name: String, val note: String) {
    val label: String get() = when (status) {
        "TESTED" -> "Implemented and verified"
        "DEVICE" -> "Implemented but not verified on a physical device"
        "PARTIAL" -> "Partially implemented"
        "SIM" -> "Simulated"
        else -> "Not implemented"
    }
    val color: Int get() = when (status) { "TESTED" -> Ui.ACCENT; "DEVICE" -> Ui.YELLOW; "PARTIAL" -> Ui.BLUE; "SIM" -> Ui.BLUE; else -> Ui.RED }
}

object FeatureMatrix {
    fun load(ctx: Context): List<Feature> = try {
        ctx.assets.open("feature_status.txt").bufferedReader().useLines { seq ->
            seq.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull {
                val p = it.split('|'); if (p.size >= 4) Feature(p[0], p[1], p[2], p[3]) else null
            }.toList()
        }
    } catch (_: Exception) { emptyList() }
}
