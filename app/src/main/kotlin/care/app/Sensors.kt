package care.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import care.core.Orientation

/**
 * Camera orientation from the rotation-vector sensor (gyro + accelerometer + magnetometer fusion done by Android).
 * Used for gyro-assisted label prediction while a marker is briefly out of view.
 */
class OrientationProvider(ctx: Context) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val m = FloatArray(9)
    @Volatile var current: Orientation? = null
        private set
    @Volatile var lastEventMs = 0L
        private set
    /** Surface.ROTATION_x in degrees; the game is locked to landscape so this is 90 or 270. Updated by the game runtime. */
    @Volatile var screenRotationDeg = 90
    val available: Boolean get() = sensor != null
    val usesMagnetometer: Boolean get() = sensor?.type == Sensor.TYPE_ROTATION_VECTOR

    fun start() { sensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() { sm.unregisterListener(this) }

    override fun onSensorChanged(e: SensorEvent) {
        val v = if (e.values.size > 4) e.values.copyOf(4) else e.values
        try {
            SensorManager.getRotationMatrixFromVector(m, v)
            current = Orientation(m.copyOf(), screenRotationDeg)
            lastEventMs = android.os.SystemClock.elapsedRealtime()
        } catch (_: IllegalArgumentException) {
        }
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
}
