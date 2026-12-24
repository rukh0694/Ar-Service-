package care.app

import android.content.Context
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import care.core.CameraIntrinsics
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * CameraX preview + analysis on the selected standard rear camera at 1.0x zoom.
 *
 * Milestone K: preview resolution is deliberately separate from analysis resolution.
 * High/Ultra show the sharpest camera image the phone/display can provide while marker,
 * face and person analysis stay at a lower, frame-rate-safe size.
 *
 * B1 changes from v1.2:
 * - The camera is chosen from Camera2 characteristics (CameraCaps), not assumed
 *   to be DEFAULT_BACK_CAMERA, and zoom is explicitly set to 1.0x after binding.
 * - Milestone N match mode requests preview/analysis sizes matching the
 *   complete landscape phone aspect ratio as closely as the camera allows,
 *   then PreviewView FILL_CENTER fills the screen at 1.0x zoom with only the
 *   minimum edge crop and no stretching. ArOverlayView uses the same
 *   PreviewTransform, so brackets/crosshair stay aligned. Portrait enrollment
 *   keeps the sensor-aspect target.
 * - stop() unbinds everything and shuts the analysis thread down so the camera
 *   is released when leaving gameplay.
 */
class CameraController(
    private val ctx: Context,
    private val owner: LifecycleOwner,
    private val previewView: PreviewView,
    private val profile: Profile,
    private val onImage: (ImageProxy) -> Unit,
    private val onError: (String) -> Unit,
    private val fullScreenLandscape: Boolean = false
) {
    private var provider: ProcessCameraProvider? = null
    private var executor: ExecutorService? = null
    private var camera: Camera? = null
    @Volatile var running = false
        private set
    @Volatile var selectedCameraId: String? = null
        private set
    @Volatile var appliedZoomRatio: Float? = null
        private set

    fun start() {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val cameras = CameraCaps.enumerate(ctx)
                val selected = CameraCaps.selectStandardRear(cameras)
                selectedCameraId = selected?.id
                Diag.log("camera", "enumerated ${cameras.size} cameras; selected rear=${selected?.id ?: "default"}")
                if (selected != null) Diag.log("camera", selected.describe())

                val selectorBuilder = CameraSelector.Builder()
                    .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                if (selected != null) {
                    val wantedId = selected.id
                    selectorBuilder.addCameraFilter { infos ->
                        val match = infos.filter {
                            try { Camera2CameraInfo.from(it).cameraId == wantedId } catch (_: Throwable) { false }
                        }
                        if (match.isEmpty()) {
                            Diag.log("camera", "WARNING selected camera $wantedId not exposed by CameraX; using default back camera")
                            infos
                        } else match
                    }
                }

                val displayAspect = if (fullScreenLandscape) {
                    val metrics = ctx.resources.displayMetrics
                    val longSide = maxOf(metrics.widthPixels, metrics.heightPixels).toDouble()
                    val shortSide = minOf(metrics.widthPixels, metrics.heightPixels).toDouble()
                    if (shortSide > 0) (longSide / shortSide).coerceIn(1.6, 2.4) else null
                } else null
                if (displayAspect != null) Diag.log("camera", "full-screen landscape aspect target=$displayAspect zoom=1.0")

                fun selectorFor(target: Size): ResolutionSelector =
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                        )
                        .build()

                val exec = Executors.newSingleThreadExecutor()
                executor = exec
                // MAX asks for the largest streams first. Only if CameraX cannot bind
                // that combination at all do we retry lower stream sizes, so the match
                // still opens instead of showing a black camera.
                val attempts = when (profile) {
                    Profile.MAXIMUM -> listOf(Profile.MAXIMUM, Profile.ULTRA, Profile.HIGH, Profile.BALANCED)
                    Profile.ULTRA -> listOf(Profile.ULTRA, Profile.HIGH, Profile.BALANCED)
                    else -> listOf(profile)
                }
                var cam: Camera? = null
                var lastError: Throwable? = null
                for (attempt in attempts) {
                    val analysisTarget = targetSize(selected, attempt.analysisW, attempt.analysisH, displayAspect)
                    val previewTarget = targetSize(selected, attempt.previewW, attempt.previewH, displayAspect)
                    val preview = Preview.Builder().setResolutionSelector(selectorFor(previewTarget)).build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setResolutionSelector(selectorFor(analysisTarget))
                        .build()
                    analysis.setAnalyzer(exec) { img ->
                        try { onImage(img) } catch (t: Throwable) { Diag.log("camera", "analysis error: ${t.message}") } finally { img.close() }
                    }
                    try {
                        p.unbindAll()
                        cam = p.bindToLifecycle(owner, selectorBuilder.build(), preview, analysis)
                        Diag.log(
                            "camera",
                            "bound profile=${attempt.id} previewTarget=${previewTarget.width}x${previewTarget.height} " +
                                "analysisTarget=${analysisTarget.width}x${analysisTarget.height}"
                        )
                        break
                    } catch (t: Throwable) {
                        lastError = t
                        Diag.log("camera", "bind failed for ${attempt.id}: ${t.message}; trying lower stream size")
                    }
                }
                val boundCamera = cam ?: throw (lastError ?: IllegalStateException("Camera bind failed"))
                camera = boundCamera
                val cam2 = boundCamera
                try {
                    cam2.cameraControl.setZoomRatio(1.0f)
                    appliedZoomRatio = cam2.cameraInfo.zoomState.value?.zoomRatio
                } catch (t: Throwable) {
                    Diag.log("camera", "setZoomRatio(1.0) failed: ${t.message}")
                }
                running = true
                Diag.log(
                    "camera",
                    "bound camera=${selectedCameraId ?: "default"} requestedProfile=${profile.id} zoom=${appliedZoomRatio ?: "unknown"}"
                )
            } catch (t: Throwable) {
                onError(t.message ?: t.javaClass.simpleName)
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun stop() {
        running = false
        try { provider?.unbindAll() } catch (_: Throwable) {}
        executor?.shutdown()
        executor = null
        camera = null
        Diag.log("camera", "camera released")
    }

    companion object {
        fun targetSize(
            selected: CameraInfoSummary?,
            budgetW: Int,
            budgetH: Int,
            displayAspect: Double? = null
        ): Size {
            if (displayAspect != null && displayAspect > 1.0) {
                // Keep the profile's long-side resolution, but shape the stream
                // like the complete landscape phone. This avoids a small
                // letterboxed square and avoids digital zoom: the camera stays
                // at 1.0x and only unavoidable edge crop remains.
                val w = max(320, (budgetW / 2) * 2)
                val h = max(240, ((w / displayAspect) / 2.0).roundToInt() * 2)
                return Size(w, h)
            }
            val active = selected?.activeArray ?: return Size(budgetW, budgetH)
            val longSide = max(active.width, active.height).toDouble()
            val shortSide = minOf(active.width, active.height).toDouble()
            if (longSide <= 0.0 || shortSide <= 0.0) return Size(budgetW, budgetH)
            val aspect = longSide / shortSide
            val budgetPx = budgetW.toDouble() * budgetH.toDouble()
            var w = kotlin.math.sqrt(budgetPx * aspect)
            var h = w / aspect
            w = (w / 2.0).roundToInt() * 2.0
            h = (h / 2.0).roundToInt() * 2.0
            return Size(max(320, w.toInt()), max(240, h.toInt()))
        }

        fun probeIntrinsics(ctx: Context, w: Int, h: Int, cameraId: String? = null): CameraIntrinsics {
            try {
                val cameras = CameraCaps.enumerate(ctx)
                val chosen = cameras.firstOrNull { it.id == cameraId }
                    ?: CameraCaps.selectStandardRear(cameras)
                if (chosen != null) {
                    val focal = chosen.focalLengthsMm.minOrNull()?.toDouble()
                    val sensorLong = listOfNotNull(chosen.sensorWidthMm, chosen.sensorHeightMm).maxOrNull()?.toDouble()
                    if (focal != null && sensorLong != null) {
                        CameraIntrinsics.fromSensor(focal, sensorLong, w, h)?.let { return it }
                    }
                }
            } catch (t: Throwable) {
                Diag.log("camera", "intrinsics probe failed: ${t.message}")
            }
            return CameraIntrinsics.fromFov(w, h)
        }
    }
}
