package care.app

import android.content.Context
import care.face.FaceDetection
import org.opencv.core.Mat
import org.opencv.core.CvType
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.FaceDetectorYN
import org.opencv.objdetect.FaceRecognizerSF
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * On-device face detection (YuNet, MIT) and embedding (SFace = MobileFaceNet trained with the SFace loss, Apache-2.0),
 * both run by OpenCV's DNN module that is already part of the app. Fully offline; model files ship inside the APK.
 * Face DETECTION alone never identifies anybody: identities come only from embedding similarity against consented templates.
 * Source/licences/sizes: docs/MODELS.md. Nothing here stores an image.
 */
class FaceEngine(private val ctx: Context) {
    companion object {
        const val DET_NAME = "face_detection_yunet_2023mar.onnx"
        const val DET_SHA = "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"
        const val DET_SIZE = 232589L
        const val REC_NAME = "face_recognition_sface_2021dec.onnx"
        const val REC_SHA = "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79"
        const val REC_SIZE = 38696353L
        private const val MAX_DETECT_SIDE = 640.0

        /** True if the APK actually contains the model files (the build workflow downloads them). */
        fun modelsBundled(ctx: Context): Boolean = try {
            ctx.assets.open("models/$DET_NAME").close(); ctx.assets.open("models/$REC_NAME").close(); true
        } catch (_: Exception) { false }
    }

    @Volatile var available = false
        private set
    @Volatile var error: String? = null
        private set
    private var detector: FaceDetectorYN? = null
    private var recognizer: FaceRecognizerSF? = null
    private var inW = 0
    private var inH = 0
    private var small: Mat? = null
    private var faces: Mat? = null
    private var aligned: Mat? = null
    private var feat: Mat? = null
    private var row: Mat? = null
    private var released = false
    private val fbuf = FloatArray(15)

    init {
        try {
            System.loadLibrary("opencv_java4")
            val det = prepare(DET_NAME, DET_SHA, DET_SIZE)
            val rec = prepare(REC_NAME, REC_SHA, REC_SIZE)
            detector = FaceDetectorYN.create(det.absolutePath, "", Size(320.0, 320.0), 0.8f, 0.3f, 200)
            recognizer = FaceRecognizerSF.create(rec.absolutePath, "")
            faces = Mat(); aligned = Mat(); feat = Mat(); row = Mat(1, 15, CvType.CV_32FC1); small = Mat()
            available = true
            Diag.log("face", "models loaded")
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            Diag.log("face", "face engine unavailable: $error")
        }
    }

    /** Copies the model from assets to private storage once and verifies its SHA-256 (refuses a wrong file). */
    private fun prepare(name: String, sha: String, size: Long): File {
        val dir = File(ctx.filesDir, "models").also { it.mkdirs() }
        val f = File(dir, name)
        if (f.exists() && f.length() == size) return f
        val md = MessageDigest.getInstance("SHA-256")
        try {
            ctx.assets.open("models/$name").use { ins ->
                FileOutputStream(f).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = ins.read(buf); if (n < 0) break; out.write(buf, 0, n); md.update(buf, 0, n) }
                }
            }
        } catch (e: java.io.FileNotFoundException) {
            f.delete(); throw IllegalStateException("model $name is not bundled in this build")
        }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        if (got != sha || f.length() != size) { f.delete(); throw IllegalStateException("model $name failed integrity check") }
        return f
    }

    /** Detect faces in an UPRIGHT BGR frame; coordinates are returned in that frame's pixels. */
    @Synchronized fun detect(bgr: Mat): List<FaceDetection> {
        val det = detector ?: return emptyList()
        if (released || !available) return emptyList()
        val fm = faces ?: return emptyList()
        val sc = minOf(1.0, MAX_DETECT_SIDE / maxOf(bgr.cols(), bgr.rows()))
        val src: Mat
        if (sc < 1.0) {
            val sm = small!!
            Imgproc.resize(bgr, sm, Size(bgr.cols() * sc, bgr.rows() * sc), 0.0, 0.0, Imgproc.INTER_AREA)
            src = sm
        } else src = bgr
        if (src.cols() != inW || src.rows() != inH) { inW = src.cols(); inH = src.rows(); det.setInputSize(Size(inW.toDouble(), inH.toDouble())) }
        det.detect(src, fm)
        val out = ArrayList<FaceDetection>(fm.rows())
        for (i in 0 until fm.rows()) {
            fm.get(i, 0, fbuf)
            val k = 1.0 / sc
            out.add(FaceDetection(
                fbuf[0] * k, fbuf[1] * k, fbuf[2] * k, fbuf[3] * k,
                DoubleArray(10) { fbuf[4 + it] * k }, fbuf[14].toDouble()
            ))
        }
        return out
    }

    /** 128-d embedding of one detected face (aligned from its 5 landmarks), or null on failure. */
    @Synchronized fun embed(bgr: Mat, d: FaceDetection): FloatArray? {
        val rec = recognizer ?: return null
        if (released || !available) return null
        val r = row ?: return null
        val vals = floatArrayOf(
            d.x.toFloat(), d.y.toFloat(), d.w.toFloat(), d.h.toFloat(),
            d.lm[0].toFloat(), d.lm[1].toFloat(), d.lm[2].toFloat(), d.lm[3].toFloat(), d.lm[4].toFloat(),
            d.lm[5].toFloat(), d.lm[6].toFloat(), d.lm[7].toFloat(), d.lm[8].toFloat(), d.lm[9].toFloat(), d.score.toFloat()
        )
        r.put(0, 0, vals)
        val al = aligned ?: return null
        val ft = feat ?: return null
        return try {
            rec.alignCrop(bgr, r, al)
            rec.feature(al, ft)
            val n = ft.cols() * ft.rows()
            if (n <= 0) null else FloatArray(n).also { ft.get(0, 0, it) }
        } catch (t: Throwable) { Diag.log("face", "embed failed: ${t.message}"); null }
    }

    @Synchronized fun release() {
        released = true; available = false
        for (m in listOf(small, faces, aligned, feat, row)) m?.release()
        small = null; faces = null; aligned = null; feat = null; row = null
        detector = null; recognizer = null
        Diag.log("face", "face engine released")
    }
}
