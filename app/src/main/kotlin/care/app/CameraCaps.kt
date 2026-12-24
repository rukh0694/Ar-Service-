package care.app

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Size
import kotlin.math.abs
import kotlin.math.atan

/**
 * Camera2 enumeration and standard-rear-lens selection (Milestone B1).
 *
 * "Standard rear 1x" is chosen from measured characteristics, never assumed:
 * among back-facing cameras we prefer a logical camera (so CameraX can bind it)
 * whose horizontal field of view is closest to a normal phone main lens
 * (~72 degrees). Ultra-wide (much wider) and telephoto (much narrower) lose.
 * The full enumeration is shown in Device Check so the choice can be verified
 * on each phone; nothing here claims the result before that check.
 */
class CameraInfoSummary(
    val id: String,
    val facing: Int?,                 // CameraCharacteristics.LENS_FACING_*
    val isLogical: Boolean,
    val physicalIds: Set<String>,
    val focalLengthsMm: List<Float>,
    val sensorWidthMm: Float?,
    val sensorHeightMm: Float?,
    val sensorOrientationDeg: Int?,
    val zoomMin: Float?,
    val zoomMax: Float?,
    val hardwareLevel: Int?,
    val activeArray: Size?,
    val previewSizes: List<Size>,
    val analysisSizes: List<Size>,
    val fpsRanges: List<String>
) {
    val isBack: Boolean get() = facing == CameraCharacteristics.LENS_FACING_BACK

    /** Horizontal FOV in degrees from the shortest listed focal length, or null if unknown. */
    fun horizontalFovDeg(): Double? {
        val f = focalLengthsMm.minOrNull()?.toDouble() ?: return null
        val w = sensorWidthMm?.toDouble() ?: return null
        if (f <= 0.0 || w <= 0.0) return null
        return Math.toDegrees(2.0 * atan(w / (2.0 * f)))
    }

    fun describe(): String {
        val facingName = when (facing) {
            CameraCharacteristics.LENS_FACING_BACK -> "back"
            CameraCharacteristics.LENS_FACING_FRONT -> "front"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "external"
            else -> "unknown"
        }
        val fov = horizontalFovDeg()?.let { "%.0f° HFOV".format(it) } ?: "HFOV unknown"
        val zoom = if (zoomMin != null && zoomMax != null) "zoom %.2f–%.2f×".format(zoomMin, zoomMax) else "zoom range unknown"
        val sizes = previewSizes.take(4).joinToString { "${it.width}×${it.height}" }
        return "Camera $id: $facingName${if (isLogical) ", logical (physical: ${physicalIds.joinToString()})" else ""}, " +
            "focal ${focalLengthsMm.joinToString { "%.2f".format(it) }} mm, $fov, sensor " +
            "${sensorWidthMm?.let { "%.2f".format(it) } ?: "?"}×${sensorHeightMm?.let { "%.2f".format(it) } ?: "?"} mm, " +
            "orientation ${sensorOrientationDeg ?: "?"}°, $zoom, preview sizes: $sizes"
    }
}

object CameraCaps {
    /** Normal main-lens horizontal FOV target used only to rank candidates. */
    const val TARGET_HFOV_DEG = 72.0

    fun enumerate(ctx: Context): List<CameraInfoSummary> {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val out = ArrayList<CameraInfoSummary>()
        for (id in cm.cameraIdList) {
            try {
                val c = cm.getCameraCharacteristics(id)
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toList() ?: emptyList()
                val isLogical = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
                val physical = if (Build.VERSION.SDK_INT >= 28) c.physicalCameraIds else emptySet()
                val zoomRange = if (Build.VERSION.SDK_INT >= 30)
                    c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                fun sizes(cls: Class<*>): List<Size> =
                    (map?.getOutputSizes(cls)?.toList() ?: emptyList())
                        .sortedByDescending { it.width.toLong() * it.height }
                val sensor = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                out.add(
                    CameraInfoSummary(
                        id = id,
                        facing = c.get(CameraCharacteristics.LENS_FACING),
                        isLogical = isLogical,
                        physicalIds = physical,
                        focalLengthsMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList() ?: emptyList(),
                        sensorWidthMm = sensor?.width,
                        sensorHeightMm = sensor?.height,
                        sensorOrientationDeg = c.get(CameraCharacteristics.SENSOR_ORIENTATION),
                        zoomMin = zoomRange?.lower,
                        zoomMax = zoomRange?.upper,
                        hardwareLevel = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL),
                        activeArray = active?.let { Size(it.width(), it.height()) },
                        previewSizes = sizes(android.graphics.SurfaceTexture::class.java),
                        analysisSizes = sizes(android.media.ImageReader::class.java),
                        fpsRanges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                            ?.map { "${it.lower}–${it.upper}" } ?: emptyList()
                    )
                )
            } catch (t: Throwable) {
                Diag.log("camera", "enumerate $id failed: ${t.message}")
            }
        }
        return out
    }

    /**
     * Rank back cameras: logical first (bindable by CameraX), then HFOV closest
     * to a normal main lens. Returns null only when no back camera exists.
     */
    fun selectStandardRear(cameras: List<CameraInfoSummary>): CameraInfoSummary? {
        val back = cameras.filter { it.isBack }
        if (back.isEmpty()) return null
        return back.sortedWith(
            compareByDescending<CameraInfoSummary> { it.isLogical }
                .thenBy { it.horizontalFovDeg()?.let { fov -> abs(fov - TARGET_HFOV_DEG) } ?: Double.MAX_VALUE }
                .thenBy { it.id }
        ).first()
    }

    fun report(ctx: Context): String {
        val cams = enumerate(ctx)
        val sel = selectStandardRear(cams)
        val sb = StringBuilder()
        sb.append("Cameras found: ${cams.size}\n")
        for (c in cams) sb.append("• ").append(c.describe()).append('\n')
        sb.append(
            if (sel != null) "Selected standard rear camera: ${sel.id} (zoom set to 1.0× in match)"
            else "Selected standard rear camera: NONE FOUND"
        )
        return sb.toString()
    }
}
