package com.vereda.gps

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Hacia dónde apunta el teléfono (rumbo magnético, 0-360).
 * Acostado manda la parte superior del teléfono; vertical, la cámara trasera.
 */
object Compass : SensorEventListener {
    private val _heading = MutableStateFlow<Float?>(null)
    val heading: StateFlow<Float?> = _heading.asStateFlow()
    private val _available = MutableStateFlow(true)
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private var sm: SensorManager? = null
    private val r = FloatArray(9)
    private var sx = 0.0
    private var sy = 0.0
    private var seen = false

    fun start(ctx: Context) {
        if (sm != null) return
        val m = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val s = m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: m.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        if (s == null) { _available.value = false; return }
        sm = m
        m.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sm?.unregisterListener(this)
        sm = null
        seen = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(r, e.values)
        // r convierte ejes del teléfono a (Este, Norte, Arriba)
        val topE = r[1].toDouble(); val topN = r[4].toDouble()          // parte superior
        val backE = -r[2].toDouble(); val backN = -r[5].toDouble()      // cara trasera
        val h = if (hypot(backE, backN) > hypot(topE, topN)) atan2(backE, backN) else atan2(topE, topN)
        sx = if (seen) sx + 0.25 * (sin(h) - sx) else sin(h)
        sy = if (seen) sy + 0.25 * (cos(h) - sy) else cos(h)
        seen = true
        _heading.value = Geo.norm(Math.toDegrees(atan2(sx, sy))).toFloat()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
