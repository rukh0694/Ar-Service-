package care.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Milestone N full HUD editor.
 *
 * Landscape-only editor screen (like a match) so positions match gameplay;
 * Done/Back returns to portrait Settings. Every match button can be dragged,
 * resized and made more/less transparent. Changes save immediately on this
 * phone and are applied by GameScreen in the next match. Reset restores the
 * original screenshot-matched layout.
 */
fun MainActivity.showHudEditor() {
    stopGameIfAny()
    handler.removeCallbacksAndMessages(null)
    screen = "hudeditor"
    applyMatchLandscape()

    val root = FrameLayout(this)
    root.setBackgroundColor(0xFF07111F.toInt())
    root.addView(HudEditorBackdrop(this), FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

    var safeLeft = 0
    var safeTop = 0
    var safeRight = 0
    var safeBottom = 0
    val buttons = LinkedHashMap<String, Button>()
    val placements = HashMap<String, HudPlacement>()
    var selectedKey = "fire"

    fun contentW(): Int = (root.width - safeLeft - safeRight).coerceAtLeast(1)
    fun contentH(): Int = (root.height - safeTop - safeBottom).coerceAtLeast(1)

    fun placementFor(spec: HudControlSpec): HudPlacement =
        placements[spec.key] ?: prefs.hudPlacement(spec.key)
            ?: HudLayout.defaultPlacement(spec, contentW(), contentH())

    fun buttonBackground(spec: HudControlSpec, selected: Boolean): GradientDrawable {
        val a = Color.alpha(spec.background)
        val light = Color.argb(
            a,
            minOf(255, Color.red(spec.background) + 38),
            minOf(255, Color.green(spec.background) + 42),
            minOf(255, Color.blue(spec.background) + 48)
        )
        val dark = Color.argb(
            a,
            (Color.red(spec.background) * 0.55f).toInt(),
            (Color.green(spec.background) * 0.55f).toInt(),
            (Color.blue(spec.background) * 0.62f).toInt()
        )
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(light, spec.background, dark)).apply {
            cornerRadius = Ui.dpf(if (spec.circular) 999f else 10f)
            setStroke(Ui.dp(if (selected) 3 else 1), if (selected) Ui.ACCENT else 0x88FFFFFF.toInt())
        }
    }

    lateinit var selectedLabel: TextView
    fun refreshSelectedLabel() {
        val spec = HudLayout.spec(selectedKey)
        val p = placementFor(spec)
        selectedLabel.text = "${spec.label.replace('\n', ' ')}  •  Size ${(p.scale * 100).roundToInt()}%  •  Opacity ${(p.opacity * 100).roundToInt()}%"
    }

    fun applyButton(spec: HudControlSpec) {
        val button = buttons[spec.key] ?: return
        val p = placementFor(spec).sanitized()
        placements[spec.key] = p
        val w = HudLayout.widthPx(spec, p)
        val h = HudLayout.heightPx(spec, p)
        val cw = contentW()
        val ch = contentH()
        val centerX = (p.centerX * cw).coerceIn(w / 2f, maxOf(w / 2f, cw - w / 2f))
        val centerY = (p.centerY * ch).coerceIn(h / 2f, maxOf(h / 2f, ch - h / 2f))
        val lp = (button.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.START)
        lp.width = w
        lp.height = h
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = safeLeft + (centerX - w / 2f).roundToInt()
        lp.topMargin = safeTop + (centerY - h / 2f).roundToInt()
        lp.rightMargin = 0
        lp.bottomMargin = 0
        button.layoutParams = lp
        button.textSize = spec.textSp * p.scale
        button.alpha = p.opacity
        button.background = buttonBackground(spec, spec.key == selectedKey)
        button.elevation = Ui.dpf(if (spec.key == selectedKey) 12f else 7f)
    }

    fun applyAll() {
        for (spec in HudLayout.specs) applyButton(spec)
        refreshSelectedLabel()
    }

    fun select(key: String) {
        selectedKey = key
        applyAll()
    }

    fun saveSelected(transform: (HudPlacement) -> HudPlacement) {
        val spec = HudLayout.spec(selectedKey)
        val updated = transform(placementFor(spec)).sanitized()
        placements[selectedKey] = updated
        prefs.saveHudPlacement(selectedKey, updated)
        applyAll()
    }

    for (spec in HudLayout.specs) {
        val button = Button(this).apply {
            text = spec.label
            textSize = spec.textSp
            setTextColor(0xFFFFFFFF.toInt())
            isAllCaps = false
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(Ui.dp(2), 0, Ui.dp(2), 0)
            if (spec.key == "swap") {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, 0, Ui.dp(8), 0)
            }
        }
        var downRawX = 0f
        var downRawY = 0f
        var startCenterX = 0.5f
        var startCenterY = 0.5f
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    select(spec.key)
                    val p = placementFor(spec)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startCenterX = p.centerX
                    startCenterY = p.centerY
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val cw = contentW().toFloat()
                    val ch = contentH().toFloat()
                    val p = placementFor(spec)
                    val w = HudLayout.widthPx(spec, p).toFloat()
                    val h = HudLayout.heightPx(spec, p).toFloat()
                    val minX = (w / 2f / cw).coerceAtMost(0.5f)
                    val minY = (h / 2f / ch).coerceAtMost(0.5f)
                    val updated = p.copy(
                        centerX = (startCenterX + (event.rawX - downRawX) / cw).coerceIn(minX, 1f - minX),
                        centerY = (startCenterY + (event.rawY - downRawY) / ch).coerceIn(minY, 1f - minY)
                    ).sanitized()
                    placements[spec.key] = updated
                    applyButton(spec)
                    refreshSelectedLabel()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.saveHudPlacement(spec.key, placementFor(spec))
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }
        buttons[spec.key] = button
        root.addView(button, FrameLayout.LayoutParams(Ui.dp(spec.widthDp), Ui.dp(spec.heightDp), Gravity.TOP or Gravity.START))
    }

    // Compact editor toolbar at top-centre; match buttons remain draggable around it.
    val toolbar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.glass(0xE6101820.toInt(), 14, 0xAA3DDC97.toInt())
        setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6))
        elevation = Ui.dpf(16f)
    }
    selectedLabel = Ui.tv(this, "FIRE", 13f, Ui.TEXT, true).apply {
        gravity = Gravity.CENTER
        minWidth = Ui.dp(190)
    }
    toolbar.addView(selectedLabel, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))

    fun toolButton(label: String, action: () -> Unit) {
        val b = Ui.btn(this, label) { action() }.apply {
            textSize = 13f
            minWidth = Ui.dp(54); minimumWidth = Ui.dp(54)
            minHeight = Ui.dp(44); minimumHeight = Ui.dp(44)
            setPadding(Ui.dp(6), 0, Ui.dp(6), 0)
        }
        toolbar.addView(b, LinearLayout.LayoutParams(Ui.WRAP, Ui.dp(44)).also { it.leftMargin = Ui.dp(6) })
    }

    toolButton("Size −") { saveSelected { it.copy(scale = it.scale - 0.1f) } }
    toolButton("Size +") { saveSelected { it.copy(scale = it.scale + 0.1f) } }
    toolButton("Opacity −") { saveSelected { it.copy(opacity = it.opacity - 0.1f) } }
    toolButton("Opacity +") { saveSelected { it.copy(opacity = it.opacity + 0.1f) } }
    toolButton("Reset") {
        prefs.resetHudLayout()
        placements.clear()
        for (spec in HudLayout.specs) {
            placements[spec.key] = HudLayout.defaultPlacement(spec, contentW(), contentH())
        }
        applyAll()
        toast("HUD reset to default")
    }
    toolButton("Done") { showSettings() }

    root.addView(
        toolbar,
        FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also {
            it.topMargin = Ui.dp(8)
        }
    )

    val hint = Ui.tv(
        this,
        "Drag any button. Tap a button, then use Size / Opacity. Changes save automatically.",
        13f, Ui.TEXT, true
    ).apply {
        gravity = Gravity.CENTER
        background = Ui.glass(0xAA101820.toInt(), 10, 0x663DDC97)
        setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(6))
        elevation = Ui.dpf(15f)
    }
    root.addView(
        hint,
        FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also {
            it.topMargin = Ui.dp(64)
        }
    )

    root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyAll() }
    // Backdrop fills the complete phone; draggable controls stay in safe areas.
    root.setOnApplyWindowInsetsListener { _, insets ->
        val cutout = insets.displayCutout
        safeLeft = maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0)
        safeTop = maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0)
        safeRight = maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0)
        safeBottom = maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
        applyAll()
        insets
    }
    setContentView(root)
    root.requestApplyInsets()
    root.post { applyAll() }
}

/** Fake match backdrop so the editor layout is judged against the real HUD areas. */
private class HudEditorBackdrop(ctx: android.content.Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = 0xCCFFFFFF.toInt()
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE8EEF4.toInt()
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        // Full-screen camera-like backdrop (editor only; no camera is opened here).
        fill.shader = android.graphics.LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xFF10243A.toInt(), 0xFF07111F.toInt(), 0xFF123524.toInt()),
            null, android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        // Score panels / timer / roster / HP-ammo placeholders matching match HUD areas.
        fun panel(left: Float, top: Float, pw: Float, ph: Float, color: Int, label: String) {
            rect.set(left, top, left + pw, top + ph)
            fill.color = color
            canvas.drawRoundRect(rect, 9f * d, 9f * d, fill)
            stroke.color = 0x88FFFFFF.toInt()
            canvas.drawRoundRect(rect, 9f * d, 9f * d, stroke)
            text.textSize = 13f * d
            canvas.drawText(label, left + pw / 2f, top + ph / 2f + 5f * d, text)
        }
        panel(w / 2f - 150f * d, 104f * d, 92f * d, 42f * d, 0xCC174A7A.toInt(), "BLUE 0")
        panel(w / 2f - 46f * d, 104f * d, 92f * d, 42f * d, 0xCC101820.toInt(), "05:00")
        panel(w / 2f + 58f * d, 104f * d, 92f * d, 42f * d, 0xCC7A1F24.toInt(), "RED 0")
        panel(w - 150f * d, 104f * d, 132f * d, 92f * d, 0x99101820.toInt(), "TEAM")
        panel(12f * d, h - 118f * d, 196f * d, 42f * d, 0x99101820.toInt(), "HP 100   AMMO 30")

        // Centre crosshair: this is the aim point in a match.
        val cx = w / 2f
        val cy = h / 2f
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 2.5f * d
        canvas.drawLine(cx - 24f * d, cy, cx - 8f * d, cy, stroke)
        canvas.drawLine(cx + 8f * d, cy, cx + 24f * d, cy, stroke)
        canvas.drawLine(cx, cy - 24f * d, cx, cy - 8f * d, stroke)
        canvas.drawLine(cx, cy + 8f * d, cx, cy + 24f * d, stroke)
    }
}
