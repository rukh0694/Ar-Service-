package care.core

import kotlin.math.max

/**
 * Single coordinate transform shared by the camera preview, AR brackets, crosshair
 * targeting and (in later milestones) the 3D weapon and scope.
 *
 * Milestone N uses FILL_CENTER for matches: the 1.0x camera image fills the
 * complete landscape phone screen with no black bars and no stretching. Only
 * the minimum edge crop needed to match the phone aspect ratio is applied;
 * camera zoom itself stays at 1.0x. Coordinates in the analysis frame are
 * normalised (u, v in 0..1, upright); screen coordinates are pixels in the view.
 */
class PreviewTransform(
    val frameW: Int,
    val frameH: Int,
    val viewW: Int,
    val viewH: Int,
    /** Milestone F live scope: digital magnification about the image centre (1.0 = normal).
     *  The preview view is scaled by the same factor, so brackets/reticle stay aligned.
     *  Digital crop magnifies existing sensor pixels; it creates no new detail. */
    val zoom: Double = 1.0
) {
    /** Pixels per analysis-frame pixel. max() = fill complete screen (FILL_CENTER), times scope zoom. */
    val scale: Double =
        if (frameW <= 0 || frameH <= 0 || viewW <= 0 || viewH <= 0) 0.0
        else max(viewW.toDouble() / frameW, viewH.toDouble() / frameH) * zoom.coerceAtLeast(1.0)

    val drawnW: Double = frameW * scale
    val drawnH: Double = frameH * scale
    val offsetX: Double = (viewW - drawnW) / 2.0
    val offsetY: Double = (viewH - drawnH) / 2.0

    fun toScreenX(u: Double): Float = (offsetX + u * drawnW).toFloat()
    fun toScreenY(v: Double): Float = (offsetY + v * drawnH).toFloat()

    /** Centre of the drawn camera image; with FILL_CENTER this is also the complete-screen centre. */
    fun centreX(): Float = (offsetX + drawnW / 2.0).toFloat()
    fun centreY(): Float = (offsetY + drawnH / 2.0).toFloat()

    companion object {
        fun of(frameW: Int, frameH: Int, viewW: Int, viewH: Int, zoom: Double = 1.0) =
            PreviewTransform(frameW, frameH, viewW, viewH, zoom)
    }
}
