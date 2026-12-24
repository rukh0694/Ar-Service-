package care.app

import care.face.BodyDescriptor
import care.face.PersonBox
import care.face.PersonDetection
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfRect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.HOGDescriptor
import kotlin.math.max
import kotlin.math.min

/**
 * Milestone D person detection: OpenCV's built-in HOG people detector (Dalal-Triggs SVM,
 * shipped inside OpenCV, no extra model download, fully offline) run on a downscaled grey
 * frame, with non-maximum suppression. Appearance descriptors are sampled from the colour
 * frame inside each box; the frame itself is never stored.
 *
 * Honest limits: HOG is an older detector. It works best on upright full bodies and can
 * miss partial/occluded people. That is why identity also uses face anchors and tracking,
 * why UNKNOWN is preferred over a guess, and why accuracy must be measured on the target
 * phones (docs/PHONE_TEST_PLAN_D.md) before any claim is made.
 */
class PersonDetector {
    private var hog: HOGDescriptor? = null
    private val grey = Mat()
    private val small = Mat()
    @Volatile var available = false
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var lastMs = 0.0
        private set

    init {
        try {
            System.loadLibrary("opencv_java4")
            hog = HOGDescriptor().apply { setSVMDetector(HOGDescriptor.getDefaultPeopleDetector()) }
            available = true
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            Diag.log("person", "HOG detector unavailable: $error")
        }
    }

    /** Detect people in an UPRIGHT BGR frame. Boxes are in that frame's pixels. */
    @Synchronized fun detect(bgr: Mat): List<PersonDetection> {
        val h = hog ?: return emptyList()
        if (!available) return emptyList()
        val t0 = System.nanoTime()
        return try {
            Imgproc.cvtColor(bgr, grey, Imgproc.COLOR_BGR2GRAY)
            val scale = min(1.0, 480.0 / max(grey.cols(), grey.rows()))
            val src: Mat
            if (scale < 1.0) {
                Imgproc.resize(grey, small, Size(grey.cols() * scale, grey.rows() * scale), 0.0, 0.0, Imgproc.INTER_AREA)
                src = small
            } else src = grey
            val rects = MatOfRect()
            val weights = MatOfDouble()
            h.detectMultiScale(src, rects, weights, 0.0, Size(8.0, 8.0), Size(16.0, 16.0), 1.05, 2.0, false)
            val rectArr = rects.toArray()
            val weightArr = weights.toArray()
            rects.release(); weights.release()
            val k = 1.0 / scale
            var boxes = rectArr.mapIndexed { i, r ->
                PersonBox(r.x * k, r.y * k, r.width * k, r.height * k,
                    if (i < weightArr.size) weightArr[i] else 0.0)
            }.filter { it.h >= 48 && it.w >= 16 }
            // non-maximum suppression: keep strongest, drop heavily overlapping boxes
            boxes = boxes.sortedByDescending { it.score }
            val kept = ArrayList<PersonBox>()
            for (b in boxes) if (kept.none { it.iou(b) > 0.45 }) kept.add(b)
            kept.take(12).map { PersonDetection(it, descriptor(bgr, it)) }
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            Diag.log("person", "detect failed: $error")
            emptyList()
        } finally {
            lastMs = (System.nanoTime() - t0) / 1e6
        }
    }

    /** Sample a 16x32 RGB grid from inside [box] (inset to reduce background) and build the descriptor. */
    fun descriptor(bgr: Mat, box: PersonBox): BodyDescriptor? {
        val cols = 16; val rows = 32
        val x0 = (box.x + box.w * 0.18).toInt().coerceIn(0, bgr.cols() - 1)
        val x1 = (box.x + box.w * 0.82).toInt().coerceIn(x0 + 1, bgr.cols())
        val y0 = (box.y + box.h * 0.08).toInt().coerceIn(0, bgr.rows() - 1)
        val y1 = (box.y + box.h * 0.96).toInt().coerceIn(y0 + 1, bgr.rows())
        val pixels = IntArray(cols * rows)
        val buf = ByteArray(3)
        for (r in 0 until rows) {
            val y = y0 + (y1 - y0) * r / rows
            for (c in 0 until cols) {
                val x = x0 + (x1 - x0) * c / cols
                bgr.get(y, x, buf)
                val b = buf[0].toInt() and 0xFF
                val g = buf[1].toInt() and 0xFF
                val rr = buf[2].toInt() and 0xFF
                pixels[r * cols + c] = (rr shl 16) or (g shl 8) or b
            }
        }
        return BodyDescriptor.fromSamples(pixels, cols, rows, box.w / max(1.0, box.h))
    }

    /** Body box estimated below a detected face (front view), used for face-anchored enrollment. */
    fun bodyBoxBelowFace(faceX: Double, faceY: Double, faceW: Double, faceH: Double, frameW: Int, frameH: Int): PersonBox {
        val w = faceW * 3.2
        val h = faceH * 7.0
        val x = (faceX + faceW / 2 - w / 2).coerceIn(0.0, max(0.0, frameW - w))
        val y = (faceY - faceH * 0.4).coerceIn(0.0, max(0.0, frameH - h))
        return PersonBox(x, y, min(w, frameW.toDouble()), min(h, frameH.toDouble()))
    }

    @Synchronized fun release() {
        grey.release(); small.release()
        hog = null; available = false
    }
}
