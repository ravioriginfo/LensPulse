package com.ravi.lenspulse.tracker

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/** Two strong shakes within a second toggle LensPulse. Listens only while an app screen is resumed. */
class ShakeDetector(context: Context, private val onShake: () -> Unit) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var listening = false
    private var firstAt = 0L
    private var lastTrigger = 0L

    fun start() {
        if (listening || sm == null) return
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        listening = sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!listening) return
        sm?.unregisterListener(this)
        listening = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        if (g < 2.7f) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastTrigger < 1_500) return
        if (now - firstAt in 120..1_000) {
            lastTrigger = now
            firstAt = 0
            onShake()
        } else {
            firstAt = now
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
