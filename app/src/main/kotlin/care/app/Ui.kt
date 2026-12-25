package care.app

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Tiny programmatic UI kit (no XML layouts => fewer build-time failure points). */
object Ui {
    val BG = 0xFF0D131A.toInt()
    val CARD = 0xFF1E2A38.toInt()
    val CARD2 = 0xFF2A3A4D.toInt()
    val TEXT = 0xFFE8EEF4.toInt()
    val MUTED = 0xFF8FA3B8.toInt()
    val ACCENT = 0xFF3DDC97.toInt()
    val RED = 0xFFFF5A5F.toInt()
    val BLUE = 0xFF4DA3FF.toInt()
    val GREEN = 0xFF6BD968.toInt()
    val YELLOW = 0xFFFFC857.toInt()
    val GREY = 0xFF7A8794.toInt()

    private var menuBackground: Bitmap? = null
    private var menuBackgroundTried = false

    private fun pageBackground(ctx: Context): android.graphics.drawable.Drawable {
        if (!menuBackgroundTried) {
            menuBackgroundTried = true
            menuBackground = try {
                val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                ctx.assets.open("graphics/menu_background.webp").use {
                    BitmapFactory.decodeStream(it, null, options)
                }
            } catch (_: Throwable) { null }
        }
        val bitmap = menuBackground
        return if (bitmap != null) {
            LayerDrawable(arrayOf(
                BitmapDrawable(ctx.resources, bitmap),
                ColorDrawable(0xB307111F.toInt())
            ))
        } else {
            GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF07111F.toInt(), BG, 0xFF10243A.toInt(), 0xFF07111F.toInt()))
        }
    }

    fun teamColor(team: Int): Int = when (team) { 1 -> BLUE; 2 -> RED; 3 -> GREEN; 4 -> YELLOW; else -> RED }
    fun teamName(team: Int): String = care.core.PlayerRules.TEAM_NAMES.getOrElse(team) { "T$team" }

    fun dp(v: Int): Int = (v * Resources.getSystem().displayMetrics.density).toInt()
    fun dpf(v: Float): Float = v * Resources.getSystem().displayMetrics.density

    val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun lp(w: Int = MATCH, h: Int = WRAP, top: Int = 0, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).also { it.topMargin = dp(top) }

    fun bg(color: Int, radiusDp: Int = 14, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(radiusDp.toFloat()); if (stroke != 0) setStroke(dp(2), stroke)
    }

    /** Milestone K glass/metal gradient used by menus and match controls. */
    fun glass(color: Int, radiusDp: Int = 14, stroke: Int = 0x668FEFFF): GradientDrawable {
        val a = Color.alpha(color)
        val light = Color.argb(a, minOf(255, Color.red(color) + 38), minOf(255, Color.green(color) + 42), minOf(255, Color.blue(color) + 48))
        val dark = Color.argb(a, (Color.red(color) * 0.55f).toInt(), (Color.green(color) * 0.55f).toInt(), (Color.blue(color) * 0.62f).toInt())
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(light, color, dark)).apply {
            cornerRadius = dpf(radiusDp.toFloat())
            if (stroke != 0) setStroke(dp(1), stroke)
        }
    }

    fun tv(ctx: Context, text: String, sp: Float = 15f, color: Int = TEXT, bold: Boolean = false): TextView = TextView(ctx).apply {
        this.text = text; textSize = sp; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun btn(ctx: Context, text: String, enabled: Boolean = true, primary: Boolean = false, onClick: () -> Unit): Button = Button(ctx).apply {
        this.text = text
        isAllCaps = false
        textSize = 16f
        setTextColor(if (primary) BG else TEXT)
        background = glass(if (primary) ACCENT else CARD2, 14, if (primary) 0xFFB9FFE2.toInt() else 0x553DDC97)
        minHeight = dp(52); minimumHeight = dp(52)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.45f
        setOnClickListener { onClick() }
    }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = glass(CARD, 16, 0x334DA3FF)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    fun row(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun edit(ctx: Context, hint: String, value: String = "", number: Boolean = false, caps: Boolean = false): EditText = EditText(ctx).apply {
        this.hint = hint; setText(value); setTextColor(TEXT); setHintTextColor(MUTED); textSize = 17f
        background = bg(CARD2, 12); setPadding(dp(12), dp(10), dp(12), dp(10))
        inputType = when { number -> InputType.TYPE_CLASS_NUMBER; caps -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS else -> InputType.TYPE_CLASS_TEXT }
        isSingleLine = true
    }

    /** A screen: returns (root, content). Content is a vertical list inside a scroll view with a title bar. */
    fun page(ctx: Context, title: String, subtitle: String = "", largeText: Boolean = false, onBack: (() -> Unit)? = null): Pair<View, LinearLayout> {
        val outer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = pageBackground(ctx)
        }
        val top = row(ctx).apply { setPadding(dp(16), dp(14), dp(16), dp(4)) }
        if (onBack != null) top.addView(btn(ctx, "‹ Back") { onBack() }.apply { minWidth = dp(90); minimumWidth = dp(90) }, lp(WRAP, WRAP))
        top.addView(tv(ctx, "CARE", 18f, ACCENT, true).apply { setPadding(dp(12), 0, 0, 0) })
        outer.addView(top, lp())
        outer.addView(tv(ctx, title, if (largeText) 28f else 24f, TEXT, true).apply { setPadding(dp(16), dp(4), dp(16), 0) }, lp())
        if (subtitle.isNotEmpty()) outer.addView(tv(ctx, subtitle, 13f, MUTED).apply { setPadding(dp(16), dp(2), dp(16), dp(8)) }, lp())
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(24)) }
        outer.addView(ScrollView(ctx).apply { isFillViewport = true; addView(content, ViewGroup.LayoutParams(MATCH, WRAP)) }, lp(MATCH, 0, 0, 1f))
        return Pair(outer, content)
    }

    fun note(ctx: Context, text: String, color: Int = MUTED): TextView = tv(ctx, text, 13f, color).apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }

    /** +/- stepper row that reports the new value. */
    fun stepper(ctx: Context, label: String, value: Int, min: Int, max: Int, step: Int, fmt: (Int) -> String = { it.toString() }, onChange: (Int) -> Unit): View {
        var v = value
        val r = row(ctx)
        val t = tv(ctx, "$label: ${fmt(v)}", 15f)
        fun refresh() { t.text = "$label: ${fmt(v)}" }
        r.addView(t, lp(0, WRAP, 0, 1f))
        r.addView(btn(ctx, "−") { v = (v - step).coerceAtLeast(min); refresh(); onChange(v) }.apply { minWidth = dp(56); minimumWidth = dp(56) }, lp(WRAP, WRAP))
        r.addView(btn(ctx, "+") { v = (v + step).coerceAtMost(max); refresh(); onChange(v) }.apply { minWidth = dp(56); minimumWidth = dp(56) }, lp(WRAP, WRAP).also { it.leftMargin = dp(8) })
        return r
    }

    fun color(c: Int, alpha: Int): Int = Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c))
}
