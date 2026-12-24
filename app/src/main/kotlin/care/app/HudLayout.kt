package care.app

import kotlin.math.roundToInt

/**
 * Milestone N full HUD editor model.
 *
 * A placement stores the button centre as fractions of the usable landscape
 * screen, plus a size scale and opacity. Fractions (rather than pixels) keep
 * the same layout sensible on different landscape resolutions/aspect ratios.
 * No placement means "use the original screenshot-matched default position".
 */
data class HudPlacement(
    val centerX: Float,
    val centerY: Float,
    val scale: Float = 1f,
    val opacity: Float = 1f
) {
    fun sanitized(): HudPlacement = HudPlacement(
        centerX.coerceIn(0f, 1f),
        centerY.coerceIn(0f, 1f),
        scale.coerceIn(0.6f, 1.6f),
        opacity.coerceIn(0.25f, 1f)
    )

    fun encode(): String {
        val p = sanitized()
        return "${p.centerX},${p.centerY},${p.scale},${p.opacity}"
    }

    companion object {
        fun decode(raw: String?): HudPlacement? {
            val parts = raw?.split(',') ?: return null
            if (parts.size != 4) return null
            val values = parts.map { it.toFloatOrNull() ?: return null }
            return HudPlacement(values[0], values[1], values[2], values[3]).sanitized()
        }
    }
}

data class HudControlSpec(
    val key: String,
    val label: String,
    val widthDp: Int,
    val heightDp: Int,
    val textSp: Float,
    val background: Int,
    val circular: Boolean
)

object HudLayout {
    private val dark = 0xCC101820.toInt()

    val specs: List<HudControlSpec> = listOf(
        HudControlSpec("pause", "❚❚", 52, 52, 16f, dark, true),
        HudControlSpec("settings", "⚙", 52, 52, 22f, dark, true),
        HudControlSpec("fire", "FIRE", 104, 104, 18f, 0xCCB02020.toInt(), true),
        HudControlSpec("run", "RUN", 68, 68, 13f, dark, true),
        HudControlSpec("ads", "ADS", 68, 68, 13f, dark, true),
        HudControlSpec("scope", "SCOPE", 58, 58, 10f, dark, true),
        HudControlSpec("reload", "RELOAD", 64, 56, 11f, dark, false),
        HudControlSpec("grenade", "GRENADE\n2", 64, 56, 11f, dark, false),
        HudControlSpec("medical", "MEDICAL\n3", 64, 56, 11f, dark, false),
        HudControlSpec("swap", "⇄ SWITCH", 196, 52, 11f, 0x990A1420.toInt(), false)
    )

    fun spec(key: String): HudControlSpec = specs.first { it.key == key }

    /** Original screenshot-matched centre, in pixels inside the usable content area. */
    fun defaultCenterPx(spec: HudControlSpec, contentW: Int, contentH: Int): Pair<Float, Float> {
        fun dp(v: Int): Float = Ui.dpf(v.toFloat())
        val w = contentW.toFloat()
        val h = contentH.toFloat()
        return when (spec.key) {
            "pause" -> Pair(dp(38), dp(38))
            "settings" -> Pair(w - dp(38), dp(38))
            "fire" -> Pair(w - dp(70), h - dp(144))
            "run" -> Pair(w - dp(52), h - dp(48))
            "ads" -> Pair(w - dp(130), h - dp(48))
            "scope" -> Pair(w - dp(130), h - dp(119))
            "reload" -> Pair(w / 2f - dp(72), h - dp(42))
            "grenade" -> Pair(w / 2f, h - dp(42))
            "medical" -> Pair(w / 2f + dp(72), h - dp(42))
            "swap" -> Pair(dp(110), h - dp(40))
            else -> Pair(w / 2f, h / 2f)
        }
    }

    fun defaultPlacement(spec: HudControlSpec, contentW: Int, contentH: Int): HudPlacement {
        if (contentW <= 0 || contentH <= 0) return HudPlacement(0.5f, 0.5f)
        val (x, y) = defaultCenterPx(spec, contentW, contentH)
        return HudPlacement(x / contentW, y / contentH).sanitized()
    }

    fun widthPx(spec: HudControlSpec, placement: HudPlacement): Int =
        Ui.dp((spec.widthDp * placement.sanitized().scale).roundToInt().coerceAtLeast(36))

    fun heightPx(spec: HudControlSpec, placement: HudPlacement): Int =
        Ui.dp((spec.heightDp * placement.sanitized().scale).roundToInt().coerceAtLeast(36))
}
