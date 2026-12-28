package io.github.timofiedler.sleepalarm.night

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.PowerManager
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.log

/** Misst den Puls in kurzen Abständen statt dauerhaft, weil der optische Sensor viel Strom braucht. */
class PulseSampler(private val context: Context, private val handler: Handler, private val onPulse: (Long, Float) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleepalarm:pulse").apply { setReferenceCounted(false) }
    private val values = mutableListOf<Float>()
    private var lastStart = 0L
    private var rejected: String? = null
    private var running = false

    /** Regelmäßig aufrufen; startet eine Messung, wenn die letzte lange genug her ist. */
    fun poll(now: Long, inWindow: Boolean, test: Boolean) {
        val every = when { test -> 15_000L; inWindow -> 2 * Planner.MINUTE; else -> 5 * Planner.MINUTE }
        if (running || now - lastStart in 0 until every) return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sensor == null || !allowed(context)) { if (lastStart == 0L) log("PULSE_UNAVAILABLE sensor=${sensor != null}"); lastStart = now; return }
        lastStart = now
        values.clear()
        val duration = if (test) 8_000L else 45_000L
        wakeLock.acquire(duration + 5_000)
        running = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)
        if (running) handler.postDelayed(finish, duration) else wakeLock.release()
    }

    private val finish = Runnable {
        stop()
        // Der Median ist robust gegen die unruhigen ersten Werte.
        // Ein Wert genügt: Der Sensor meldet nur Änderungen, bei ruhigem Puls also oft nur einmal.
        if (values.isNotEmpty()) onPulse(System.currentTimeMillis(), values.sorted()[values.size / 2])
        else log("PULSE_NONE rejected=$rejected")
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(finish)
        sensors.unregisterListener(this)
        if (wakeLock.isHeld) wakeLock.release()
    }

    override fun onSensorChanged(event: SensorEvent) {
        // Ohne Hautkontakt meldet der Sensor 0 oder "unzuverlässig".
        if (event.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_LOW && event.values[0] in 30f..220f) values += event.values[0]
        else rejected = "${event.values[0]}/${event.accuracy}"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED
    }
}
