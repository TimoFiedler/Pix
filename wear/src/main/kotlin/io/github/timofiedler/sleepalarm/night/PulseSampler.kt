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
import kotlin.math.sqrt

/**
 * Misst den Puls: vor dem Weckfenster 45 s alle 5 min, weil der optische Sensor viel Strom braucht,
 * im Weckfenster durchgehend mit einem Ergebnis je Minute.
 */
class PulseSampler(private val context: Context, private val handler: Handler, private val onPulse: (Long, Float, Float) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleepalarm:pulse").apply { setReferenceCounted(false) }
    private val values = mutableListOf<Float>()
    private var last: Float? = null
    private var lastStart = 0L
    private var running = false
    private var continuous = false
    private var rejected: String? = null

    /** Regelmäßig aufrufen; startet eine Messung, wenn die letzte lange genug her ist. */
    fun poll(now: Long, inWindow: Boolean, test: Boolean) {
        continuous = inWindow && !test
        if (running || !continuous && now - lastStart in 0 until (if (test) 15_000L else 5 * Planner.MINUTE)) return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sensor == null || !allowed(context)) { if (lastStart == 0L) log("PULSE_UNAVAILABLE sensor=${sensor != null}"); lastStart = now; return }
        lastStart = now
        values.clear(); last = null
        running = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)
        if (running) next(when { continuous -> Planner.MINUTE; test -> 8_000L; else -> 45_000L })
    }

    private fun next(duration: Long) {
        wakeLock.acquire(duration + 5_000)
        handler.postDelayed(finish, duration)
    }

    private val finish = Runnable {
        // Der Sensor meldet nur Änderungen: Blieb der Puls gleich, gilt der letzte Wert weiter.
        if (values.isEmpty()) last?.let { values += it }
        if (values.isNotEmpty()) {
            val median = values.sorted()[values.size / 2]
            onPulse(System.currentTimeMillis(), median, spread(values))
        } else log("PULSE_NONE rejected=$rejected")
        values.clear()
        if (continuous) next(Planner.MINUTE) else stop()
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
        if (event.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_LOW && event.values[0] in 30f..220f) {
            values += event.values[0]; last = event.values[0]
        } else { rejected = "${event.values[0]}/${event.accuracy}"; last = null }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED

        /** Standardabweichung in Schlägen pro Minute. */
        fun spread(v: List<Float>): Float {
            if (v.size < 2) return 0f
            val m = v.average()
            return sqrt(v.sumOf { (it - m) * (it - m) } / v.size).toFloat()
        }
    }
}
