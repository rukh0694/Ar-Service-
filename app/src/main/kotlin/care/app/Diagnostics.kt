package care.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Profile(
    val id: String, val label: String, val shortLabel: String,
    val previewW: Int, val previewH: Int,
    val analysisW: Int, val analysisH: Int,
    val effectsLevel: Int, val msaaSamples: Int, val note: String
) {
    LOW("low", "Low", "Low", 1280, 720, 960, 540, 0, 0,
        "720p camera preview, 540p analysis, minimal effects. Coolest and longest battery."),
    BALANCED("balanced", "Balanced", "Bal.", 1600, 900, 1280, 720, 1, 2,
        "900p camera preview, 720p analysis, detailed weapons and light effects."),
    HIGH("high", "High", "High", 1920, 1080, 1280, 720, 2, 4,
        "1080p camera preview, 720p analysis, detailed materials, hands, muzzle flash, tracers and 4x anti-aliasing."),
    ULTRA("ultra", "Ultra", "Ultra", 2560, 1440, 1600, 900, 3, 4,
        "Maximum camera resolution the phone offers (up to 1440p preview), 900p analysis and every effect. Can heat the phone and drain battery; adaptive quality still protects frame rate."),
    MAXIMUM("maximum", "Maximum", "MAX", 3840, 2160, 1920, 1080, 4, 8,
        "Milestone M maximum graphics: highest camera preview the phone offers (up to 4K target), 1080p analysis, 4K weapon/material textures, dense geometry, PBR-style lighting, textured effects and 8x anti-aliasing when the GPU offers it. No adaptive graphics downgrade. Expect lag, heat and fast battery drain on weaker phones.");

    companion object { fun fromId(id: String): Profile? = values().firstOrNull { it.id == id } }
}

class DeviceCaps(
    val model: String, val sdk: Int, val memClassMb: Int, val lowRam: Boolean, val cores: Int,
    val hasGyro: Boolean, val hasRotationVector: Boolean, val hasCamera: Boolean, val recommended: Profile
)

object DeviceProfile {
    fun probe(ctx: Context): DeviceCaps {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val pm = ctx.packageManager
        val low = am.isLowRamDevice
        val mem = am.memoryClass
        val cores = Runtime.getRuntime().availableProcessors()
        // Milestone M direction: maximum graphics is the default/recommended profile.
        // Lower profiles remain available in Settings, but the app no longer chooses
        // a cooler profile for the player.
        val rec = Profile.MAXIMUM
        return DeviceCaps(
            "${Build.MANUFACTURER} ${Build.MODEL}", Build.VERSION.SDK_INT, mem, low, cores,
            sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null,
            sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null || sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null,
            pm.hasSystemFeature("android.hardware.camera"), rec
        )
    }
}

/** Counters, a small ring-buffer log, and a plain-text support report. Everything stays on the device unless the user shares it. */
object Diag {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Volatile var renderFps = 0f
    @Volatile var analysisMsEma = 0.0
    @Volatile var analysisFps = 0f
    @Volatile var framesAnalysed = 0L
    @Volatile var framesSkipped = 0L
    @Volatile var guardActive = false
    /** Milestone I: measured analysis-time distribution + adaptive quality level. */
    val analysisStats = care.core.RollingStats()
    @Volatile var qualityLevel = 0
    @Volatile var faceDetectMsEma = 0.0
    @Volatile var faceEmbedMsEma = 0.0
    @Volatile var faceEmbeds = 0L
    private var rCount = 0; private var rStart = 0L
    private var aCount = 0; private var aStart = 0L

    @Synchronized fun log(tag: String, msg: String) {
        Log.i("CARE/$tag", msg)
        lines.addLast("${fmt.format(Date())} [$tag] $msg")
        while (lines.size > 300) lines.removeFirst()
    }

    fun renderFrame(nowMs: Long) {
        if (rStart == 0L) rStart = nowMs
        rCount++
        if (nowMs - rStart >= 1000) { renderFps = rCount * 1000f / (nowMs - rStart); rCount = 0; rStart = nowMs }
    }

    fun analysisDone(ms: Double, nowMs: Long) {
        analysisStats.add(ms)
        analysisMsEma = if (analysisMsEma == 0.0) ms else analysisMsEma * 0.9 + ms * 0.1
        framesAnalysed++
        if (aStart == 0L) aStart = nowMs
        aCount++
        if (nowMs - aStart >= 1000) { analysisFps = aCount * 1000f / (nowMs - aStart); aCount = 0; aStart = nowMs }
    }

    fun batteryTempC(ctx: Context): Float? {
        val i: Intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (t == Int.MIN_VALUE) null else t / 10f
    }

    fun batteryPercent(ctx: Context): Int? {
        val i: Intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (l < 0 || s <= 0) null else l * 100 / s
    }

    fun thermalStatus(ctx: Context): Int = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus

    fun thermalLabel(s: Int) = when (s) {
        PowerManager.THERMAL_STATUS_NONE -> "normal"; PowerManager.THERMAL_STATUS_LIGHT -> "light"
        PowerManager.THERMAL_STATUS_MODERATE -> "moderate"; PowerManager.THERMAL_STATUS_SEVERE -> "severe"
        PowerManager.THERMAL_STATUS_CRITICAL -> "critical"; PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"; else -> "?"
    }

    fun freeMemMb(ctx: Context): Long {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi.availMem / (1024 * 1024)
    }

    @Synchronized fun report(ctx: Context, extra: String): String {
        val c = DeviceProfile.probe(ctx)
        val sb = StringBuilder()
        sb.append("CARE support report\n")
        sb.append("Device: ${c.model} | Android SDK ${c.sdk} | cores ${c.cores} | memClass ${c.memClassMb} MB | lowRam ${c.lowRam}\n")
        sb.append("Sensors: gyro=${c.hasGyro} rotationVector=${c.hasRotationVector} camera=${c.hasCamera}\n")
        try { sb.append(CameraCaps.report(ctx)).append('\n') } catch (t: Throwable) { sb.append("Camera report failed: ${t.message}\n") }
        sb.append("Battery: ${batteryPercent(ctx) ?: "?"}% ${batteryTempC(ctx) ?: "?"} C | thermal ${thermalLabel(thermalStatus(ctx))} | free RAM ${freeMemMb(ctx)} MB\n")
        sb.append("Perf: render ${"%.1f".format(renderFps)} fps | analysis ${"%.1f".format(analysisFps)} fps, ema ${"%.1f".format(analysisMsEma)} ms p50 ${"%.1f".format(analysisStats.p50())} p95 ${"%.1f".format(analysisStats.p95())} ms | quality level $qualityLevel | analysed $framesAnalysed skipped $framesSkipped\n")
        sb.append("Face: detect ${"%.1f".format(faceDetectMsEma)} ms, embed ${"%.1f".format(faceEmbedMsEma)} ms, embeddings $faceEmbeds, models bundled=${FaceEngine.modelsBundled(ctx)}\n")
        if (extra.isNotBlank()) sb.append(extra).append('\n')
        sb.append("--- log ---\n")
        for (l in lines) sb.append(l).append('\n')
        return sb.toString()
    }
}
