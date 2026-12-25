package care.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import care.visual.AppearanceDescriptor
import care.visual.BodyKeypoint
import care.visual.BodyPoint
import care.visual.PersonBox
import care.visual.PersonDetection
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Real multi-person human detection + body keypoints: RTMO-m (OpenMMLab MMPose,
 * Apache-2.0), a one-stage pose model run fully on-device with ONNX Runtime.
 * Input is a 640x640 letterboxed BGR frame (pad 114, pixels 0..255), exactly the
 * preprocessing used by MMPose/rtmlib. Outputs are person boxes with scores and
 * COCO-17 keypoints. CARE discards the five head points and never uses them.
 *
 * Appearance descriptors are sampled from keypoint-defined chest and leg regions,
 * so clothing colour/pattern analysis follows the body in front, side and back views.
 */
class VisualPoseEngine(private val ctx: Context, failed: Boolean = false) {
    @Volatile var available = false
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var lastMs = 0.0
        private set
    @Volatile var backend = "not started"
        private set

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private val input = FloatArray(3 * INPUT * INPUT)
    private var resized: Mat? = null
    private var canvas: Mat? = null

    init {
        if (failed) {
            error = "visual engine unavailable"
        } else try {
            check(NativeLibs.loadOpenCv()) { NativeLibs.openCvError ?: "OpenCV native load failed" }
            resized = Mat(); canvas = Mat()
            val bytes = ctx.assets.open("models/$MODEL_NAME").use { it.readBytes() }
            require(bytes.size > 1_000_000) { "visual model asset is missing or truncated (${bytes.size} bytes)" }
            val e = OrtEnvironment.getEnvironment()
            env = e
            session = try {
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(4)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    try { addNnapi() } catch (_: Throwable) { /* CPU fallback below */ }
                }
                backend = "ONNX Runtime (NNAPI if offered, CPU fallback)"
                e.createSession(bytes, opts)
            } catch (t: Throwable) {
                backend = "ONNX Runtime CPU"
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(4)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                e.createSession(bytes, opts)
            }
            available = true
            Diag.log("visual", "RTMO-m ready, backend=$backend, model=${bytes.size} bytes")
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            Diag.log("visual", "RTMO-m unavailable: $error")
        }
    }

    /** Detect people in an upright BGR frame. Boxes/keypoints are in that frame's pixels. */
    @Synchronized fun detect(bgr: Mat): List<PersonDetection> {
        val s = session ?: return emptyList()
        val e = env ?: return emptyList()
        if (!available || bgr.empty()) return emptyList()
        val t0 = System.nanoTime()
        return try {
            val scale = min(INPUT.toDouble() / bgr.cols(), INPUT.toDouble() / bgr.rows())
            val rw = max(1, (bgr.cols() * scale).toInt())
            val rh = max(1, (bgr.rows() * scale).toInt())
            val padX = (INPUT - rw) / 2
            val padY = (INPUT - rh) / 2
            val resizedMat = resized ?: Mat().also { resized = it }
            val canvasMat = canvas ?: Mat().also { canvas = it }
            Imgproc.resize(bgr, resizedMat, Size(rw.toDouble(), rh.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            canvasMat.create(INPUT, INPUT, bgr.type())
            canvasMat.setTo(org.opencv.core.Scalar(114.0, 114.0, 114.0))
            resizedMat.copyTo(canvasMat.submat(padY, padY + rh, padX, padX + rw))
            val bytes = ByteArray(INPUT * INPUT * 3)
            canvasMat.get(0, 0, bytes)
            val plane = INPUT * INPUT
            for (i in 0 until plane) {
                input[i] = (bytes[i * 3].toInt() and 0xFF).toFloat()              // B
                input[plane + i] = (bytes[i * 3 + 1].toInt() and 0xFF).toFloat()  // G
                input[plane * 2 + i] = (bytes[i * 3 + 2].toInt() and 0xFF).toFloat() // R
            }
            val inputName = s.inputNames.first()
            val tensor = OnnxTensor.createTensor(e, FloatBuffer.wrap(input), longArrayOf(1, 3, INPUT.toLong(), INPUT.toLong()))
            val result = tensor.use { s.run(mapOf(inputName to it)) }
            result.use { res ->
                val detsTensor = res.get("dets").orElse(null) ?: res[0]
                val kptsTensor = res.get("keypoints").orElse(null) ?: res[1]
                val dets = flatten(detsTensor.value)
                val kpts = flatten(kptsTensor.value)
                decode(bgr, dets, kpts, scale, padX, padY)
            }
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            Diag.log("visual", "detect failed: $error")
            emptyList()
        } finally {
            lastMs = (System.nanoTime() - t0) / 1e6
            Diag.visualMsEma = Diag.visualMsEma * 0.85 + lastMs * 0.15
        }
    }

    private fun decode(
        bgr: Mat, dets: FloatArray, kpts: FloatArray,
        scale: Double, padX: Int, padY: Int
    ): List<PersonDetection> {
        // RTMO end-to-end ONNX: dets rows are [x1,y1,x2,y2,score] (some exports add a
        // leading batch/index column); keypoints are [person][17][x,y,score].
        val detCols = when {
            dets.isNotEmpty() && dets.size % 5 == 0 && (kpts.size / 51).coerceAtLeast(1) == dets.size / 5 -> 5
            dets.isNotEmpty() && dets.size % 6 == 0 -> 6
            else -> 5
        }
        val people = min(dets.size / detCols, kpts.size / 51)
        val out = ArrayList<PersonDetection>()
        for (p in 0 until people) {
            val base = p * detCols
            val off = if (detCols == 6) 1 else 0
            val score = dets[base + off + 4].toDouble()
            if (score < SCORE_THRESHOLD) continue
            fun fx(v: Float) = ((v - padX) / scale).coerceIn(0.0, bgr.cols().toDouble())
            fun fy(v: Float) = ((v - padY) / scale).coerceIn(0.0, bgr.rows().toDouble())
            val x1 = fx(dets[base + off]); val y1 = fy(dets[base + off + 1])
            val x2 = fx(dets[base + off + 2]); val y2 = fy(dets[base + off + 3])
            val box = PersonBox(min(x1, x2), min(y1, y2), max(1.0, abs(x2 - x1)), max(1.0, abs(y2 - y1)), score)
            if (box.h < 36 || box.w < 12) continue
            val points = ArrayList<BodyKeypoint>(17)
            for (k in 0 until 17) {
                val kb = p * 51 + k * 3
                // Head points (0..4) are deliberately zeroed: CARE must not use them.
                if (k < 5) points.add(BodyKeypoint(0.0, 0.0, 0.0))
                else points.add(BodyKeypoint(fx(kpts[kb]), fy(kpts[kb + 1]), kpts[kb + 2].toDouble().coerceIn(0.0, 1.0)))
            }
            val det = PersonDetection(box, points, null)
            if (det.usableKeypoints < 4) continue
            out.add(PersonDetection(box, points, descriptor(bgr, det)))
        }
        // Model already applies NMS; keep a light duplicate guard for safety.
        val kept = ArrayList<PersonDetection>()
        for (d in out.sortedByDescending { it.box.score }) {
            if (kept.none { it.box.iou(d.box) > 0.65 }) kept.add(d)
            if (kept.size >= 24) break
        }
        return kept
    }

    private fun abs(v: Double) = if (v < 0) -v else v

    /** Sample chest/leg clothing regions defined by shoulders, hips, knees and ankles. */
    fun descriptor(bgr: Mat, det: PersonDetection): AppearanceDescriptor? {
        val cols = 16; val rows = 16
        fun pt(i: Int) = det.keypoints.getOrNull(i)
        fun usable(i: Int) = (pt(i)?.score ?: 0.0) >= 0.25
        val chest = sampleRegion(bgr, det, cols, rows, upper = true)
        val legs = sampleRegion(bgr, det, cols, rows, upper = false)
        val ls = pt(BodyPoint.LEFT_SHOULDER); val rs = pt(BodyPoint.RIGHT_SHOULDER)
        val lh = pt(BodyPoint.LEFT_HIP); val rh = pt(BodyPoint.RIGHT_HIP)
        val lk = pt(BodyPoint.LEFT_KNEE); val rk = pt(BodyPoint.RIGHT_KNEE)
        val shoulderW = if (usable(BodyPoint.LEFT_SHOULDER) && usable(BodyPoint.RIGHT_SHOULDER) && ls != null && rs != null)
            sqrt((ls.x - rs.x) * (ls.x - rs.x) + (ls.y - rs.y) * (ls.y - rs.y)) else det.box.w * 0.55
        val hipW = if (usable(BodyPoint.LEFT_HIP) && usable(BodyPoint.RIGHT_HIP) && lh != null && rh != null)
            sqrt((lh.x - rh.x) * (lh.x - rh.x) + (lh.y - rh.y) * (lh.y - rh.y)) else shoulderW * 0.8
        val torso = if (ls != null && lh != null) abs(lh.y - ls.y) else det.box.h * 0.32
        val leg = if (lh != null && lk != null) abs(lk.y - lh.y) * 2 else det.box.h * 0.45
        val proportions = doubleArrayOf(
            shoulderW / max(1.0, det.box.w),
            hipW / max(1.0, shoulderW),
            torso / max(1.0, leg),
            det.box.w / max(1.0, det.box.h),
            det.usableKeypoints / 12.0,
            det.box.score
        )
        return AppearanceDescriptor.fromRegions(chest, legs, cols, proportions)
    }

    private fun sampleRegion(bgr: Mat, det: PersonDetection, cols: Int, rows: Int, upper: Boolean): IntArray {
        val box = det.box
        fun px(i: Int, fallback: Double): Double {
            val p = det.keypoints.getOrNull(i)
            return if (p != null && p.score >= 0.25) p.x else fallback
        }
        fun py(i: Int, fallback: Double): Double {
            val p = det.keypoints.getOrNull(i)
            return if (p != null && p.score >= 0.25) p.y else fallback
        }
        val x0: Double; val x1: Double; val y0: Double; val y1: Double
        if (upper) {
            val lx = px(BodyPoint.LEFT_SHOULDER, box.x + box.w * 0.22)
            val rx = px(BodyPoint.RIGHT_SHOULDER, box.x + box.w * 0.78)
            val hx = px(BodyPoint.LEFT_HIP, box.x + box.w * 0.30)
            val hx2 = px(BodyPoint.RIGHT_HIP, box.x + box.w * 0.70)
            x0 = min(min(lx, rx), min(hx, hx2)); x1 = max(max(lx, rx), max(hx, hx2))
            y0 = min(py(BodyPoint.LEFT_SHOULDER, box.y + box.h * 0.16), py(BodyPoint.RIGHT_SHOULDER, box.y + box.h * 0.16))
            y1 = max(py(BodyPoint.LEFT_HIP, box.y + box.h * 0.52), py(BodyPoint.RIGHT_HIP, box.y + box.h * 0.52))
        } else {
            val lx = px(BodyPoint.LEFT_HIP, box.x + box.w * 0.30)
            val rx = px(BodyPoint.RIGHT_HIP, box.x + box.w * 0.70)
            val kx = px(BodyPoint.LEFT_KNEE, box.x + box.w * 0.34)
            val kx2 = px(BodyPoint.RIGHT_KNEE, box.x + box.w * 0.66)
            x0 = min(min(lx, rx), min(kx, kx2)); x1 = max(max(lx, rx), max(kx, kx2))
            y0 = min(py(BodyPoint.LEFT_HIP, box.y + box.h * 0.50), py(BodyPoint.RIGHT_HIP, box.y + box.h * 0.50))
            y1 = max(py(BodyPoint.LEFT_ANKLE, box.y + box.h * 0.96), py(BodyPoint.RIGHT_ANKLE, box.y + box.h * 0.96))
        }
        // Inset to reduce background, then sample a fixed grid.
        val ix0 = (x0 + (x1 - x0) * 0.14).toInt().coerceIn(0, bgr.cols() - 1)
        val ix1 = (x1 - (x1 - x0) * 0.14).toInt().coerceIn(ix0 + 1, bgr.cols())
        val iy0 = (y0 + (y1 - y0) * 0.06).toInt().coerceIn(0, bgr.rows() - 1)
        val iy1 = (y1 - (y1 - y0) * 0.06).toInt().coerceIn(iy0 + 1, bgr.rows())
        val pixels = IntArray(cols * rows)
        val buf = ByteArray(3)
        for (r in 0 until rows) {
            val y = iy0 + (iy1 - iy0) * r / rows
            for (c in 0 until cols) {
                val x = ix0 + (ix1 - ix0) * c / cols
                bgr.get(y, x, buf)
                val b = buf[0].toInt() and 0xFF
                val g = buf[1].toInt() and 0xFF
                val rr = buf[2].toInt() and 0xFF
                pixels[r * cols + c] = (rr shl 16) or (g shl 8) or b
            }
        }
        return pixels
    }

    @Synchronized fun release() {
        try { session?.close() } catch (_: Throwable) {}
        session = null; available = false
        resized?.release(); canvas?.release(); resized = null; canvas = null
    }

    companion object {
        const val MODEL_NAME = "rtmo_m_body7_640.onnx"
        const val INPUT = 640
        const val SCORE_THRESHOLD = 0.35

        fun modelBundled(ctx: Context): Boolean = try {
            ctx.assets.open("models/$MODEL_NAME").use { it.available() > 1_000_000 }
        } catch (_: Throwable) { false }

        private fun flatten(value: Any?): FloatArray {
            val out = ArrayList<Float>()
            fun walk(v: Any?) {
                when (v) {
                    is FloatArray -> v.forEach { out.add(it) }
                    is Array<*> -> v.forEach { walk(it) }
                    is Float -> out.add(v)
                    is Number -> out.add(v.toFloat())
                }
            }
            walk(value)
            return out.toFloatArray()
        }
    }
}
