package care.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import care.core.*
import kotlin.math.*

/**
 * Transparent AR + HUD layer drawn over the live camera preview.
 * Drawn on the Canvas (hardware accelerated). The camera is never replaced by a map.
 * Android Views (buttons) sit on top of this layer for touch input.
 */
class ArOverlayView(ctx: Context, private val rt: GameRuntime, private val prefs: Prefs, private val profile: Profile) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val sc = d * prefs.hudScale * (if (prefs.largeText) 1.2f else 1f)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d; pathEffect = DashPathEffect(floatArrayOf(14f * d, 8f * d), 0f) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; color = 0xFFB8F5D6.toInt() }
    private val r = RectF()

    /** Local HUD states set by GameScreen controls (Milestone C). */
    @Volatile var sprinting = false
    @Volatile var adsHeld = false
    /** Milestone F live scope magnification (1.0 = off). Preview is scaled by the same factor. */
    @Volatile var scopeZoom = 1f

    private fun pt(sp: Float) = sp * sc

    private fun label(c: Canvas, s: String, x: Float, y: Float, color: Int, sizeSp: Float = 13f, align: Paint.Align = Paint.Align.LEFT, bgAlpha: Int = 150) {
        text.textSize = pt(sizeSp); text.textAlign = align; text.color = color
        val w = text.measureText(s)
        val pad = 5f * d
        val left = when (align) { Paint.Align.CENTER -> x - w / 2; Paint.Align.RIGHT -> x - w; else -> x }
        r.set(left - pad, y - pt(sizeSp) - pad * 0.4f, left + w + pad, y + pad)
        fill.color = (bgAlpha shl 24) or 0x000000
        c.drawRoundRect(r, 6f * d, 6f * d, fill)
        c.drawText(s, x, y, text)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val now = SystemClock.elapsedRealtime()
        Diag.renderFrame(now)
        val v = rt.mirror.view
        val W = width; val H = height
        if (v == null) { label(c, "Waiting for match data from host…", W / 2f, H / 2f, Ui.YELLOW, 16f, Paint.Align.CENTER); return }
        val me = v.player(rt.link.myId)
        if (profile.effectsLevel >= 4) drawMaximumGrade(c, W, H, now)
        val views = rt.views()
        if (rt.visualMode) drawPersons(c, v, me, W, H) else drawTracks(c, v, me, views, W, H)
        drawCrosshair(c, v, me, views, W, H)
        if (scopeZoom > 1f) drawScope(c, W, H)
        drawTopHud(c, v, W)
        drawRoster(c, v, W)
        drawBottomHud(c, v, me, W, H)
        drawFeed(c, W, H)
        drawDamageNumbers(c, W, H)
        drawScoreToast(c, W, H)
        if (sprinting) label(c, "SPRINTING — Fire/ADS disabled • stamina ${me?.stamina ?: 0}", W / 2f, H - 86f * d, Ui.YELLOW, 13f, Paint.Align.CENTER, 170)
        else if (me?.healing == true) label(c, "HEALING… do not fire", W / 2f, H - 86f * d, Ui.GREEN, 13f, Paint.Align.CENTER, 170)
        else if (adsHeld) label(c, "AIM", W / 2f, H - 86f * d, Ui.TEXT, 12f, Paint.Align.CENTER, 140)
        if (me != null && !me.alive && v.phase == Phase.RUNNING) {
            fill.color = 0x66AA0000
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)
            label(c, "ELIMINATED", W / 2f, H * 0.42f, Ui.RED, 30f, Paint.Align.CENTER, 190)
            val s = if (v.settings.respawnSec > 0) "Respawn in ${max(0L, (v.respawnMs - (System.currentTimeMillis() - v.recvMs)) / 1000 + 1)} s" else "No respawn this match"
            label(c, s, W / 2f, H * 0.42f + pt(34f), Ui.TEXT, 16f, Paint.Align.CENTER)
        }
        drawGearFx(c, W, H, now)
        if (now < rt.damageFlashUntil) drawDamageVignette(c, W, H, 1f)
        else if (me != null && me.alive && me.hp in 1..30 && profile.effectsLevel > 0) {
            val pulse = 0.45f + 0.30f * sin(now / 180.0).toFloat()
            drawDamageVignette(c, W, H, pulse)
        }
        if (now < rt.messageUntil) label(c, rt.message, W / 2f, H * 0.30f, Ui.YELLOW, 18f, Paint.Align.CENTER, 190)
        if (prefs.showDiag) drawDiag(c, v)
    }

    /** Milestone P: thrown gear arc, flash whiteout and blue smoke cloud (original presentation). */
    private fun drawGearFx(c: Canvas, W: Int, H: Int, now: Long) {
        val thrown = now - rt.gearThrownAt
        if (thrown in 0..900) {
            val (fx, fy, fs) = ThrowArc.point(thrown / 900f)
            val x = W * (0.62f - 0.12f * fx); val y = H * (0.78f - 0.48f * fy)
            fill.color = when (rt.gearKind) { "flash" -> 0xFFFFE9A8.toInt(); "smoke" -> 0xFF7FC4FF.toInt(); else -> 0xFF9BE15D.toInt() }
            c.drawCircle(x, y, 16f * d * fs, fill)
            stroke.color = 0xAAFFFFFF.toInt(); c.drawCircle(x, y, 22f * d * fs, stroke)
        }
        if (now < rt.smokeUntil) {
            val remain = (rt.smokeUntil - now).toFloat() / PlayerRules.SMOKE_CLOUD_MS
            for (i in 0 until 26) {
                val seed = i * 73 % 100 / 100f; val seed2 = i * 37 % 100 / 100f
                fill.color = ((90 * remain).toInt().coerceIn(0,90) shl 24) or 0x3A7BD5
                c.drawCircle(W * (0.18f + 0.64f * seed), H * (0.30f + 0.45f * seed2), (46f + 38f * seed2) * d, fill)
            }
            label(c, "SMOKE", W/2f, H*0.24f, Ui.BLUE, 15f, Paint.Align.CENTER, 150)
        }
        if (now < rt.flashUntil) {
            val remain = (rt.flashUntil - now).toFloat() / PlayerRules.FLASH_WHITEOUT_MS
            fill.color = ((235 * remain).toInt().coerceIn(0,235) shl 24) or 0xFFFFFF
            c.drawRect(0f,0f,W.toFloat(),H.toFloat(),fill)
        }
    }
    /** Milestone M cinematic grade over the camera: vignette, edge glow and fine animated grain. */
    private fun drawMaximumGrade(c: Canvas, W: Int, H: Int, now: Long) {
        fill.shader = RadialGradient(W / 2f, H / 2f, max(W, H) * 0.72f,
            intArrayOf(0x00000000, 0x1A06121E, 0x52030A12), floatArrayOf(0.48f, 0.82f, 1f),
            Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)
        fill.shader = LinearGradient(0f, 0f, 0f, H.toFloat(),
            intArrayOf(0x2A0A2A3A, 0x00000000, 0x00000000, 0x30040B14),
            floatArrayOf(0f, 0.22f, 0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)
        fill.shader = null
        // Deterministic fine grain; cheap and does not obscure targets.
        fill.color = 0x16FFFFFF
        var seed = (now / 50L).toInt() * 1103515245 + 12345
        repeat(650) {
            seed = seed * 1103515245 + 12345
            val x = ((seed ushr 8) and 0xFFFF) / 65535f * W
            seed = seed * 1103515245 + 12345
            val y = ((seed ushr 8) and 0xFFFF) / 65535f * H
            c.drawRect(x, y, x + d, y + d, fill)
        }
    }

    // --- tracked players -------------------------------------------------------------

    // Milestone N: one FILL_CENTER transform shared with the full-screen preview. No stretch; minimum edge crop only.
    private fun transform(W: Int, H: Int) = PreviewTransform.of(rt.uw, rt.uh, W, H, scopeZoom.toDouble())

    private fun toScreen(u: Double, vv: Double, W: Int, H: Int): Pair<Float, Float> {
        val t = transform(W, H)
        return Pair(t.toScreenX(u), t.toScreenY(vv))
    }

    private fun drawTracks(c: Canvas, v: MatchView, me: PlayerView?, views: List<TrackView>, W: Int, H: Int) {
        if (rt.uw == 0) return
        val s = transform(W, H).scale
        for (t in views) {
            val u = t.u ?: continue; val vv = t.v ?: continue
            if (t.markerId == rt.link.myId) continue
            val p = v.player(t.markerId)
            val (x, y) = toScreen(u, vv, W, H)
            val half = (max(t.sidePx, 20.0) * s * 1.2).toFloat().coerceIn(24f * d, 220f * d)
            val color: Int
            val title: String
            if (p == null) { color = Ui.GREY; title = "UNKNOWN #${t.markerId}" }
            else {
                val mate = me != null && v.sameTeam(me, p) && p.id != me.id
                color = if (v.settings.mode == MatchMode.SQUAD) Ui.teamColor(p.team) else Ui.RED
                title = (if (mate) "ALLY " else "") + p.name + (if (!p.alive) " (down)" else "")
            }
            val lost = t.confidence == Confidence.LOST
            val paint = if (t.predicted || lost) dashed else stroke
            paint.color = if (lost) Ui.color(color, 120) else color
            drawCornerBracket(c, x, y, half, paint)
            val conf = t.confidence.label.uppercase()
            val dist = if (lost) "last ~%.0f m".format(t.distM) else "~%.0f m ±%.0f".format(t.distM, max(0.5, t.sigmaM))
            val hpText = if (p != null) "${p.hp} HP" else "UNKNOWN"
            drawNamePlate(c, title, hpText, x, y - half, color)
            val stale = if (t.ageMs > 500) " • ${"%.1f".format(t.ageMs / 1000.0)}s old" else ""
            label(c, "$dist • $conf$stale", x, y + half + pt(16f), Ui.TEXT, 11f, Paint.Align.CENTER)
        }
        if (rt.duplicateIds.isNotEmpty()) label(c, "Duplicate marker ${rt.duplicateIds.joinToString { "#$it" }} seen — ignored", W / 2f, H * 0.18f, Ui.YELLOW, 12f, Paint.Align.CENTER)
    }

    /** Screenshot-style corner bracket around a tracked player. */
    private fun drawDamageVignette(c: Canvas, W: Int, H: Int, strength: Float) {
        val a = (105 * strength.coerceIn(0f, 1f)).toInt()
        fill.shader = RadialGradient(W / 2f, H / 2f, max(W, H) * 0.62f,
            intArrayOf(0x00000000, (a shl 24) or 0xAA0000), floatArrayOf(0.52f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)
        fill.shader = null
    }

    private fun drawCornerBracket(c: Canvas, cx: Float, cy: Float, half: Float, paint: Paint) {
        if (profile.effectsLevel >= 2) {
            val glow = Paint(paint).apply { strokeWidth = paint.strokeWidth * 3.2f; alpha = 62 }
            drawCornerBracketLines(c, cx, cy, half, glow)
        }
        drawCornerBracketLines(c, cx, cy, half, paint)
    }

    private fun drawCornerBracketLines(c: Canvas, cx: Float, cy: Float, half: Float, paint: Paint) {
        val arm = half * 0.45f
        val l = cx - half; val rr = cx + half; val t = cy - half; val b = cy + half
        c.drawLine(l, t, l + arm, t, paint); c.drawLine(l, t, l, t + arm, paint)
        c.drawLine(rr - arm, t, rr, t, paint); c.drawLine(rr, t, rr, t + arm, paint)
        c.drawLine(l, b - arm, l, b, paint); c.drawLine(l, b, l + arm, b, paint)
        c.drawLine(rr, b - arm, rr, b, paint); c.drawLine(rr - arm, b, rr, b, paint)
    }

    /** Screenshot-style name + HP plate above a player bracket. */
    private fun drawNamePlate(c: Canvas, name: String, hp: String, cx: Float, bracketTop: Float, color: Int) {
        text.textSize = pt(14f); text.textAlign = Paint.Align.CENTER
        val w = max(text.measureText(name), text.measureText(hp)) + 28f * d
        val h = pt(40f)
        val top = bracketTop - h - 6f * d
        r.set(cx - w / 2, top, cx + w / 2, top + h)
        fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom,
            intArrayOf(0xE61A3048.toInt(), 0xD90A1420.toInt(), 0xE6122438.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, 7f * d, 7f * d, fill); fill.shader = null
        stroke.color = color; c.drawRoundRect(r, 6f * d, 6f * d, stroke)
        fill.color = color; c.drawCircle(cx - w / 2 + 14f * d, top + h - pt(11f), 6f * d, fill)
        text.color = Ui.TEXT
        c.drawText(name, cx + 6f * d, top + pt(17f), text)
        c.drawText(hp, cx + 6f * d, top + pt(35f), text)
    }

    /** Milestone D: body brackets with identity state/source. UNKNOWN is shown, never guessed. */
    /**
     * Visual ID labels: body bracket + body-point skeleton. A name is shown only for a
     * registered, consenting participant whose appearance evidence passed the tracker
     * rules; everyone else is UNKNOWN and not targetable.
     */
    private fun drawPersons(c: Canvas, v: MatchView, me: PlayerView?, W: Int, H: Int) {
        if (rt.uw == 0) return
        val t = transform(W, H)
        for (pv in rt.visualViews()) {
            val cx = t.toScreenX(pv.u); val cy = t.toScreenY(pv.v)
            val hw = (pv.wN * rt.uw * t.scale / 2).toFloat().coerceAtLeast(18f * d)
            val hh = (pv.hN * rt.uh * t.scale / 2).toFloat().coerceAtLeast(36f * d)
            val pl = pv.playerId?.let { v.player(it) }
            val color = when {
                pl == null -> Ui.GREY
                v.settings.mode == MatchMode.SQUAD -> Ui.teamColor(pl.team)
                else -> Ui.RED
            }
            val paint = if (pv.state == care.visual.IdentityState.LOW || pv.state == care.visual.IdentityState.LOST) dashed else stroke
            paint.color = if (pv.state == care.visual.IdentityState.LOST) Ui.color(color, 120) else color
            val armX = hw * 0.5f; val armY = hh * 0.3f
            val l = cx - hw; val rr = cx + hw; val top = cy - hh; val bot = cy + hh
            c.drawLine(l, top, l + armX, top, paint); c.drawLine(l, top, l, top + armY, paint)
            c.drawLine(rr - armX, top, rr, top, paint); c.drawLine(rr, top, rr, top + armY, paint)
            c.drawLine(l, bot - armY, l, bot, paint); c.drawLine(l, bot, l + armX, bot, paint)
            c.drawLine(rr, bot - armY, rr, bot, paint); c.drawLine(rr - armX, bot, rr, bot, paint)
            drawSkeleton(c, pv, t, color)
            val mate = pl != null && me != null && v.sameTeam(me, pl) && pl.id != me.id
            val title = if (pl == null) "UNKNOWN" else (if (mate) "ALLY " else "") + pl.name + if (!pl.alive) " (down)" else ""
            drawNamePlate(c, title, if (pl != null) "${pl.hp} HP" else "UNKNOWN", cx, top, color)
            val dist = if (pv.distM.isNaN()) "" else " • ~%.0f m ±%.0f".format(pv.distM, max(0.5, pv.sigmaM))
            label(c, "${pv.state.name} • ${pv.source.name}$dist", cx, bot + pt(16f), Ui.TEXT, 11f, Paint.Align.CENTER)
        }
        if (rt.visualError != null) label(c, "Visual ID model: ${rt.visualError}", W / 2f, H * 0.18f, Ui.RED, 12f, Paint.Align.CENTER)
        else if (rt.visualViews().isEmpty()) label(c, "Visual ID: no people detected", W / 2f, H * 0.18f, Ui.MUTED, 11f, Paint.Align.CENTER, 90)
    }

    private fun drawSkeleton(c: Canvas, pv: care.visual.VisualPersonView, t: PreviewTransform, color: Int) {
        val bones = arrayOf(
            5 to 6, 5 to 7, 7 to 9, 6 to 8, 8 to 10,
            5 to 11, 6 to 12, 11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16
        )
        val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2f * d; this.color = Ui.color(color, 190)
        }
        fun point(i: Int): Pair<Float, Float>? {
            val k = pv.keypointsN.getOrNull(i) ?: return null
            if (k.score < 0.30) return null
            return Pair(t.toScreenX(k.x), t.toScreenY(k.y))
        }
        for ((a, b) in bones) {
            val pa = point(a); val pb = point(b)
            if (pa != null && pb != null) c.drawLine(pa.first, pa.second, pb.first, pb.second, bonePaint)
        }
        // Derived neck/head position from shoulders; no facial points are used.
        val ls = point(5); val rs = point(6)
        if (ls != null && rs != null) {
            val neckX = (ls.first + rs.first) / 2; val neckY = (ls.second + rs.second) / 2
            val headY = neckY - abs(ls.first - rs.first) * 0.55f
            c.drawLine(neckX, neckY, neckX, headY, bonePaint)
            fill.color = Ui.color(color, 220)
            c.drawCircle(neckX, headY, 3.5f * d, fill)
        }
        fill.color = Ui.color(color, 220)
        for (i in care.visual.BodyPoint.USED) point(i)?.let { c.drawCircle(it.first, it.second, 2.6f * d, fill) }
    }

    /** Milestone F scope view: circular vignette + mil-dot reticle over the magnified live scene. */
    private fun drawScope(c: Canvas, W: Int, H: Int) {
        val cx = W / 2f; val cy = H / 2f
        val radius = min(W, H) * 0.46f
        // vignette: darken everything outside the scope circle
        fill.color = 0xE6000000.toInt()
        val path = android.graphics.Path().apply {
            addRect(0f, 0f, W.toFloat(), H.toFloat(), android.graphics.Path.Direction.CW)
            addCircle(cx, cy, radius, android.graphics.Path.Direction.CCW)
        }
        c.drawPath(path, fill)
        stroke.color = 0xFF000000.toInt(); stroke.strokeWidth = 6f * d
        c.drawCircle(cx, cy, radius, stroke)
        stroke.strokeWidth = 1.6f * d; stroke.color = 0xDD000000.toInt()
        c.drawLine(cx - radius, cy, cx + radius, cy, stroke)
        c.drawLine(cx, cy - radius, cx, cy + radius, stroke)
        // mil dots
        fill.color = 0xDD000000.toInt()
        for (i in -4..4) {
            if (i == 0) continue
            c.drawCircle(cx + i * radius / 5f, cy, 3f * d, fill)
            c.drawCircle(cx, cy + i * radius / 5f, 3f * d, fill)
        }
        stroke.strokeWidth = 2.5f * d
        label(c, "SCOPE ${scopeZoom.toInt()}x (digital)", cx, cy + radius + pt(20f), Ui.TEXT, 12f, Paint.Align.CENTER, 160)
    }

    private fun drawCrosshair(c: Canvas, v: MatchView, me: PlayerView?, views: List<TrackView>, W: Int, H: Int) {
        // Aim centre = centre of the complete-screen camera image.
        val t = if (rt.uw > 0) transform(W, H) else null
        val cx = t?.centreX() ?: (W / 2f); val cy = t?.centreY() ?: (H / 2f)
        var col = 0xCCFFFFFF.toInt()
        if (me != null && rt.uw > 0) {
            val pick = Targeting.pick(views, rt.uw, rt.uh) { id -> v.player(id)?.let { it.alive && it.id != me.id } == true }
            if (pick != null) { val tp = v.player(pick.markerId); col = if (tp != null && v.sameTeam(me, tp)) Ui.GREEN else Ui.RED }
        }
        if (SystemClock.elapsedRealtime() < rt.hitFlashUntil) col = Ui.YELLOW
        stroke.color = col
        val bloom = if (SystemClock.elapsedRealtime() < rt.fireFlashUntil + 160) 7f * d else 0f
        val g = (if (adsHeld) 4f * d else 8f * d) + bloom; val l = (if (adsHeld) 16f * d else 22f * d) + bloom
        if (profile.effectsLevel >= 2) {
            val glow = Paint(stroke).apply { strokeWidth = stroke.strokeWidth * 3f; alpha = 55 }
            c.drawCircle(cx, cy, l + 7f * d, glow)
        }
        c.drawLine(cx - l, cy, cx - g, cy, stroke); c.drawLine(cx + g, cy, cx + l, cy, stroke)
        c.drawLine(cx, cy - l, cx, cy - g, stroke); c.drawLine(cx, cy + g, cx, cy + l, stroke)
        if (SystemClock.elapsedRealtime() < rt.hitFlashUntil) {
            val h = 13f * d; val o = 6f * d
            c.drawLine(cx - h, cy - h, cx - o, cy - o, stroke); c.drawLine(cx + o, cy - o, cx + h, cy - h, stroke)
            c.drawLine(cx - h, cy + h, cx - o, cy + o, stroke); c.drawLine(cx + o, cy + o, cx + h, cy + h, stroke)
        }
        if (SystemClock.elapsedRealtime() < rt.fireFlashUntil) { fill.color = 0x55FFFFFF; c.drawCircle(cx, cy, 30f * d, fill) }
    }

    // --- HUD ----------------------------------------------------------------------------

    private fun fmtTime(sec: Long) = "%02d:%02d".format(sec / 60, sec % 60)

    private fun panel(c: Canvas, left: Float, top: Float, w: Float, h: Float, color: Int) {
        r.set(left, top, left + w, top + h)
        if (profile.effectsLevel > 0) {
            val light = android.graphics.Color.argb(android.graphics.Color.alpha(color),
                minOf(255, android.graphics.Color.red(color) + 34),
                minOf(255, android.graphics.Color.green(color) + 38),
                minOf(255, android.graphics.Color.blue(color) + 44))
            fill.shader = LinearGradient(left, top, left + w, top + h, intArrayOf(light, color), null, Shader.TileMode.CLAMP)
        } else fill.color = color
        c.drawRoundRect(r, 9f * d, 9f * d, fill); fill.shader = null
        stroke.color = 0xAAFFFFFF.toInt(); stroke.strokeWidth = 1.2f * d
        c.drawRoundRect(r, 8f * d, 8f * d, stroke)
        stroke.strokeWidth = 2.5f * d
    }

    private fun centred(c: Canvas, s: String, cx: Float, y: Float, color: Int, sizeSp: Float) {
        text.textSize = pt(sizeSp); text.textAlign = Paint.Align.CENTER; text.color = color
        c.drawText(s, cx, y, text)
    }

    /** Screenshot top-centre panels: Blue score | Match + timer | Red score (Squad), or FFA equivalent. */
    private fun drawTopHud(c: Canvas, v: MatchView, W: Int) {
        val totalW = min(W * 0.62f, 620f * d)
        val sideW = totalW * 0.36f
        val midW = totalW - sideW * 2
        val left = W / 2f - totalW / 2f
        val top = 8f * d
        val h = 58f * d
        val squad = v.settings.mode == MatchMode.SQUAD
        val me = v.player(rt.link.myId)
        val blueScore = v.teamScores[1] ?: 0
        val redScore = v.teamScores[2] ?: 0
        val leader = v.players.maxByOrNull { it.kills }
        panel(c, left, top, sideW, h, 0xDD0B3D91.toInt())
        panel(c, left + sideW, top, midW, h, 0xDD101418.toInt())
        panel(c, left + sideW + midW, top, sideW, h, 0xDDB01020.toInt())
        if (squad) {
            centred(c, "BLUE TEAM", left + sideW / 2, top + pt(20f), Ui.TEXT, 14f)
            centred(c, "$blueScore", left + sideW / 2, top + pt(48f), Ui.TEXT, 24f)
            centred(c, "RED TEAM", left + sideW + midW + sideW / 2, top + pt(20f), Ui.TEXT, 14f)
            centred(c, "$redScore", left + sideW + midW + sideW / 2, top + pt(48f), Ui.TEXT, 24f)
        } else {
            centred(c, "YOUR SCORE", left + sideW / 2, top + pt(20f), Ui.TEXT, 13f)
            centred(c, "${me?.kills ?: 0}", left + sideW / 2, top + pt(48f), Ui.TEXT, 24f)
            centred(c, "LEADER", left + sideW + midW + sideW / 2, top + pt(20f), Ui.TEXT, 13f)
            centred(c, "${leader?.name?.take(10) ?: "-"} ${leader?.kills ?: 0}", left + sideW + midW + sideW / 2, top + pt(48f), Ui.TEXT, 16f)
        }
        centred(c, "MATCH ${v.code}", W / 2f, top + pt(20f), Ui.TEXT, 13f)
        centred(c, fmtTime(v.timeLeftSec(System.currentTimeMillis())), W / 2f, top + pt(48f), Ui.TEXT, 22f)
        if (rt.visualMode) label(c, "ID: VISUAL (marker-free)", W / 2f, top + h + pt(16f), Ui.BLUE, 11f, Paint.Align.CENTER)
        if (Diag.guardActive) label(c, "PERF GUARD (reduced analysis)", W / 2f, top + h + pt(34f), Ui.YELLOW, 11f, Paint.Align.CENTER)
        if (!rt.visualMode && !rt.visionAvailable) label(c, "Marker vision unavailable: ${rt.visionError ?: "?"}", W / 2f, top + h + pt(52f), Ui.RED, 12f, Paint.Align.CENTER)
        else if (!rt.visualMode && rt.cameraError != null) label(c, "Camera error: ${rt.cameraError}", W / 2f, top + h + pt(52f), Ui.RED, 12f, Paint.Align.CENTER)
    }

    /** Screenshot right-side team roster (Squad) or top players (FFA). */
    private fun drawRoster(c: Canvas, v: MatchView, W: Int) {
        val w = 168f * d
        val left = W - w - 12f * d
        var y = 72f * d
        fun row(name: String, color: Int, header: Boolean = false, bg: Int = 0xCC101820.toInt()) {
            val h = if (header) 26f * d else 24f * d
            r.set(left, y, left + w, y + h)
            fill.color = bg; c.drawRect(r, fill)
            if (!header) { fill.color = color; c.drawCircle(left + 16f * d, y + h / 2, 6f * d, fill) }
            text.textSize = pt(if (header) 13f else 12f); text.textAlign = Paint.Align.LEFT; text.color = Ui.TEXT
            c.drawText(name.take(18), left + (if (header) 10f else 30f) * d, y + h - 8f * d, text)
            y += h
        }
        if (v.settings.mode == MatchMode.SQUAD) {
            for (team in 1..2) {
                val members = v.players.filter { it.team == team }
                val color = if (team == 1) Ui.BLUE else Ui.RED
                row("${if (team == 1) "BLUE" else "RED"} TEAM (${members.size})", color, header = true,
                    bg = if (team == 1) 0xDD0B3D91.toInt() else 0xDDB01020.toInt())
                for (pl in members.take(6)) {
                    val you = if (pl.id == rt.link.myId) " (You)" else ""
                    val down = if (!pl.alive) " ✕" else ""
                    row("${pl.name}$you$down", color)
                }
                if (members.size > 6) row("+${members.size - 6} more", color)
            }
        } else {
            row("PLAYERS (${v.players.size})", Ui.TEXT, header = true)
            for (pl in v.players.sortedByDescending { it.kills }.take(8)) {
                row("${pl.name}${if (pl.id == rt.link.myId) " (You)" else ""}  ${pl.kills}", Ui.RED)
            }
        }
        val (ns, nc) = rt.netState()
        label(c, "NET $ns", W - 12f * d, y + pt(18f), nc, 11f, Paint.Align.RIGHT)
    }

    /** Screenshot bottom-left HP bar + ammo/weapon panel (tap panel = switch, button in GameScreen). */
    private fun drawBottomHud(c: Canvas, v: MatchView, me: PlayerView?, W: Int, H: Int) {
        if (me == null) return
        val w = rt.currentWeapon()
        val left = 12f * d
        val panelW = 196f * d
        // HP panel
        val hpTop = H - 122f * d
        panel(c, left, hpTop, panelW, 46f * d, 0xCC101820.toInt())
        text.textSize = pt(20f); text.textAlign = Paint.Align.LEFT; text.color = Ui.TEXT
        c.drawText("+", left + 12f * d, hpTop + pt(28f), text)
        text.textSize = pt(17f)
        c.drawText("${me.hp} HP" + if (me.shield > 0) " +${me.shield}" else "", left + 42f * d, hpTop + pt(24f), text)
        val barL = left + 42f * d; val barW = panelW - 54f * d
        fill.color = 0xFF333333.toInt(); r.set(barL, hpTop + 32f * d, barL + barW, hpTop + 40f * d); c.drawRoundRect(r, 4f * d, 4f * d, fill)
        fill.color = if (me.hp > 40) 0xFF2EE66B.toInt() else Ui.RED
        r.set(barL, hpTop + 32f * d, barL + barW * me.hp / PlayerRules.MAX_HP, hpTop + 40f * d); c.drawRoundRect(r, 4f * d, 4f * d, fill)
        if (v.protectedNow) label(c, "PROTECTED", left + panelW + 8f * d, hpTop + pt(24f), Ui.YELLOW, 11f)
        // Ammo / weapon panel
        val ammoTop = H - 70f * d
        panel(c, left, ammoTop, panelW, 52f * d, 0xCC101820.toInt())
        val slot = rt.mirror.weapon.slot
        val ammo = rt.mirror.weapon.ammo[slot]
        val reloading = System.currentTimeMillis() < rt.mirror.weapon.reloadUntil
        text.textSize = pt(20f); text.color = if (ammo == 0 || reloading) Ui.YELLOW else Ui.TEXT
        c.drawText(if (reloading) "RELOADING" else "$ammo / ${w.magazine}", left + 14f * d, ammoTop + pt(26f), text)
        text.textSize = pt(12f); text.color = Ui.MUTED
        val mode = when { w.fireIntervalMs <= 250 -> "Auto"; w.id == "shotgun" -> "Pump"; else -> "Single" }
        c.drawText("${w.name} • $mode • ${w.maxRange.toInt()} m", left + 14f * d, ammoTop + pt(44f), text)
        if (ammo == 0 && !reloading) label(c, "TAP RELOAD", W / 2f, H - 86f * d, Ui.YELLOW, 14f, Paint.Align.CENTER, 180)
    }

    /** Screenshot upper-left kill feed. */
    private fun drawFeed(c: Canvas, W: Int, H: Int) {
        val now = System.currentTimeMillis()
        var y = 86f * d
        val maxLines = if (profile.effectsLevel > 0) 4 else 3
        for (e in rt.mirror.feed.toList().takeLast(maxLines)) {
            val age = now - e.timeMs
            if (age > 7000) continue
            val a = if (age > 5000) 110 else 190
            val color = when (e.kind) { "ELIM" -> Ui.RED; "HIT" -> Ui.YELLOW; else -> Ui.TEXT }
            label(c, e.text.take(42), 12f * d, y, color, 12f, Paint.Align.LEFT, a)
            y += pt(20f)
        }
    }

    /** Floating damage numbers for hits the local player lands. */
    private fun drawDamageNumbers(c: Canvas, W: Int, H: Int) {
        val now = System.currentTimeMillis()
        var slot = 0
        for (e in rt.mirror.feed.toList().takeLast(8)) {
            if (e.actor != rt.link.myId || e.dmg <= 0) continue
            val age = now - e.timeMs
            if (age !in 0..950) continue
            val k = age / 950f
            val x = W / 2f + (slot - 1) * 54f * d + sin(k * 5.0).toFloat() * 8f * d
            val y = H * 0.40f - k * 72f * d
            val alpha = (255 * (1f - k)).toInt().coerceIn(0, 255)
            text.textSize = pt(if (e.dmg >= 70) 30f else 23f)
            text.textAlign = Paint.Align.CENTER
            text.color = Ui.color(if (e.dmg >= 70) Ui.YELLOW else Ui.TEXT, alpha)
            text.setShadowLayer(6f * d, 0f, 2f * d, Ui.color(0xFF000000.toInt(), alpha))
            c.drawText("-${e.dmg}", x, y, text)
            text.clearShadowLayer()
            slot++
        }
    }

    /** Screenshot bottom-left score toast for the latest elimination. */
    private fun drawScoreToast(c: Canvas, W: Int, H: Int) {
        val now = System.currentTimeMillis()
        val e = rt.mirror.feed.toList().lastOrNull { it.kind == "ELIM" && now - it.timeMs < 4000 } ?: return
        label(c, "★ ${e.text.take(44)}", 12f * d, H - 136f * d, Ui.YELLOW, 13f, Paint.Align.LEFT, 200)
    }

    private fun drawDiag(c: Canvas, v: MatchView) {
        mono.textSize = pt(10f)
        val l = rt.link
        val rtt = (l as? care.net.ClientNode)?.rttMs ?: 0.0
        val lines = listOf(
            "render ${"%.0f".format(Diag.renderFps)} fps | analysis ${"%.0f".format(Diag.analysisFps)} fps ema ${"%.1f".format(Diag.analysisMsEma)} p95 ${"%.1f".format(Diag.analysisStats.p95())} ms | quality ${Diag.qualityLevel}",
            "tracks ${rt.views().size} dets ${rt.lastDetectionCount} | snap #${v.snapSeq} age ${System.currentTimeMillis() - v.recvMs} ms | rtt ${"%.0f".format(rtt)}",
            "cam ${rt.intrinsicsNote}",
            if (rt.visualMode) "visual: ${rt.visualCount} people, RTMO ${"%.0f".format(Diag.visualMsEma)} ms" else "marker mode",
            "orient ${if (rt.orientation.available) (if (rt.orientation.usesMagnetometer) "rotvec" else "game-rotvec") else "NONE"}"
        )
        var y = pt(110f)
        fill.color = 0x88000000.toInt(); c.drawRect(0f, y - pt(12f), width.toFloat(), y + pt(12f) * lines.size, fill)
        for (s in lines) { c.drawText(s, 8f * d, y, mono); y += pt(13f) }
    }
}
