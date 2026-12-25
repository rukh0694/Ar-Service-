package care.app

import androidx.camera.core.ImageProxy
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** YUV_420_888 camera frame -> upright BGR Mat (used by Visual ID Mode; Marker Mode keeps its grayscale path). */
class FrameConverter {
    private var nv21 = ByteArray(0)
    private var yuv: Mat? = null
    private var bgr: Mat? = null
    private var out: Mat? = null

    fun toUprightBgr(img: ImageProxy, rotationDeg: Int): Mat {
        check(NativeLibs.loadOpenCv()) { NativeLibs.openCvError ?: "OpenCV native load failed" }
        val w = img.width; val h = img.height
        val need = w * h * 3 / 2
        if (nv21.size != need) nv21 = ByteArray(need)
        val yp = img.planes[0]; val up = img.planes[1]; val vp = img.planes[2]
        val yb = yp.buffer
        yb.rewind()
        if (yp.rowStride == w) yb.get(nv21, 0, w * h) else for (r in 0 until h) { yb.position(r * yp.rowStride); yb.get(nv21, r * w, w) }
        val ub = up.buffer; val vb = vp.buffer
        val cw = w / 2; val ch = h / 2
        var o = w * h
        for (r in 0 until ch) {
            val uRow = r * up.rowStride; val vRow = r * vp.rowStride
            for (c in 0 until cw) {
                nv21[o++] = vb.get(vRow + c * vp.pixelStride)
                nv21[o++] = ub.get(uRow + c * up.pixelStride)
            }
        }
        var y = yuv
        if (y == null || y.rows() != h + h / 2 || y.cols() != w) { y?.release(); y = Mat(h + h / 2, w, CvType.CV_8UC1); yuv = y }
        y.put(0, 0, nv21)
        val b = bgr ?: Mat().also { bgr = it }
        Imgproc.cvtColor(y, b, Imgproc.COLOR_YUV2BGR_NV21)
        val code = when (((rotationDeg % 360) + 360) % 360) { 90 -> Core.ROTATE_90_CLOCKWISE; 180 -> Core.ROTATE_180; 270 -> Core.ROTATE_90_COUNTERCLOCKWISE; else -> -1 }
        if (code < 0) return b
        val o2 = out ?: Mat().also { out = it }
        Core.rotate(b, o2, code)
        return o2
    }

    fun release() { yuv?.release(); bgr?.release(); out?.release(); yuv = null; bgr = null; out = null }
}
