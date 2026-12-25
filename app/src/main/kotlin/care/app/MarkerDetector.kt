package care.app

import androidx.camera.core.ImageProxy
import care.core.RawDetection
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect
import org.opencv.objdetect.Dictionary

/**
 * ArUco (DICT_4X4_50) marker detection on the camera's luminance (Y) plane via OpenCV.
 * Marker ID == player id (0..23). Only grayscale data is processed, in memory, on this phone; nothing is stored or sent.
 */
class MarkerDetector {
    var available = false
        private set
    var error: String? = null
        private set
    private var detector: ArucoDetector? = null
    private var mat: Mat? = null
    private var bytes = ByteArray(0)

    init {
        try {
            check(NativeLibs.loadOpenCv()) { NativeLibs.openCvError ?: "OpenCV native load failed" }
            val dict: Dictionary = Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_50)
            detector = ArucoDetector(dict, DetectorParameters())
            available = true
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            Diag.log("vision", "OpenCV unavailable: $error")
        }
    }

    fun detect(img: ImageProxy): List<RawDetection> {
        val det = detector ?: return emptyList()
        val w = img.width
        val h = img.height
        val plane = img.planes[0]
        val buf = plane.buffer
        val stride = plane.rowStride
        if (bytes.size != w * h) bytes = ByteArray(w * h)
        buf.rewind()
        if (stride == w && buf.remaining() >= w * h) {
            buf.get(bytes, 0, w * h)
        } else {
            for (r in 0 until h) {
                buf.position(r * stride)
                buf.get(bytes, r * w, w)
            }
        }
        var m = mat
        if (m == null || m.rows() != h || m.cols() != w) {
            m?.release()
            m = Mat(h, w, CvType.CV_8UC1)
            mat = m
        }
        m.put(0, 0, bytes)
        val corners = ArrayList<Mat>()
        val ids = Mat()
        val out = ArrayList<RawDetection>()
        try {
            det.detectMarkers(m, corners, ids)
            val n = ids.rows()
            for (i in 0 until n) {
                val id = ids.get(i, 0)[0].toInt()
                val c = corners[i]
                val pts = DoubleArray(8)
                for (k in 0 until 4) {
                    val p = c.get(0, k)
                    pts[k * 2] = p[0]; pts[k * 2 + 1] = p[1]
                }
                out.add(RawDetection(id, pts))
            }
        } finally {
            for (c in corners) c.release()
            ids.release()
        }
        return out
    }

    fun release() { mat?.release(); mat = null }
}
