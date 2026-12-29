package io.github.timofiedler.sleepalarm.night

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Notifications
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.core.Epoch
import io.github.timofiedler.sleepalarm.core.LightSleepDetector
import io.github.timofiedler.sleepalarm.core.MotionMeter
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.NightPlan
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.log

/**
 * Misst die Nacht. Fällt dieser Dienst aus, entfällt nur das frühe Wecken: Die Weckzeit
 * stellt [AlarmEngine] unabhängig davon beim System.
 */
class TrackingService : Service(), SensorEventListener {
    private val thread = HandlerThread("tracking").apply { start() }
    private val handler = Handler(thread.looper)
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val store by lazy { NightStore(this) }
    private var wakeLock: PowerManager.WakeLock? = null

    // Nur auf dem Handler-Thread verwendet
    private var plan: NightPlan? = null
    private var meter: MotionMeter? = null
    private var detector: LightSleepDetector? = null
    private var pulse: PulseSampler? = null
    private var fast: Boolean? = null
    private var lastSample = 0L
    private var saving = false
    private var usedSettings: Any? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0
        try {
            ServiceCompat.startForeground(this, Notifications.NIGHT_ID, Notifications.night(this), type)
        } catch (e: RuntimeException) {
            log("TRACK_FOREGROUND_FAILED", e)
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        // Immer frisch planen, auch wenn Android den Dienst nach einem Abbruch selbst neu startet.
        val p = AlarmEngine.preview(this).track
        if (p == null) { stopSelf(); return START_NOT_STICKY }
        handler.post { begin(p) }
        return START_STICKY
    }

    private fun begin(p: NightPlan) {
        val old = plan
        val config = Store(this).config
        val settings = config.heartRate to config.sensitivity
        if (old == null || settings != usedSettings || old.deadline != p.deadline || old.windowStart != p.windowStart || old.isTest != p.isTest) {
            plan = p
            usedSettings = settings
            store.open(p)
            detector = LightSleepDetector(p, config.sensitivity).also { d ->
                // Nach einem Abbruch mit den bisherigen Werten dieser Nacht weitermachen.
                store.read(p.deadline)?.let { n ->
                    n.pulse.forEach { (t, bpm) -> d.addPulse(t, bpm) }
                    n.epochs.forEach(d::add)
                }
            }
            pulse?.stop()
            pulse = if (!config.heartRate) null else PulseSampler(this, handler) { t, bpm, spread ->
                store.append(p.deadline, NightLog.pulse(t, bpm, spread))
                detector?.addPulse(t, bpm)
                log("PULSE bpm=$bpm raised=${detector?.pulseRaised(t)}")
            }
            meter = MotionMeter(if (p.isTest) 5_000 else 30_000, ::onEpoch)
            fast = null
            saving = false
            wakeLock?.takeIf { it.isHeld }?.release(); wakeLock = null
            store.event(p.deadline, "measure window=${(p.deadline - p.windowStart) / Planner.MINUTE} sens=${config.sensitivity}")
            log("TRACK_START window=${p.windowStart} deadline=${p.deadline} test=${p.isTest}")
        }
        updateMode()
        handler.removeCallbacks(checker)
        handler.postDelayed(checker, CHECK_MS)
    }

    /** Vor dem Fenster stromsparend in Paketen messen, im Fenster direkt und mit wacher CPU. */
    private fun updateMode() {
        val p = plan ?: return
        if (saving) return
        val inWindow = p.isTest || System.currentTimeMillis() >= p.windowStart
        if (fast == inWindow) return
        fast = inWindow
        sensors.unregisterListener(this)
        val wakeUp = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
        val sensor = wakeUp ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) { log("NO_ACCELEROMETER"); return }
        val needCpu = inWindow || wakeUp == null
        if (needCpu && wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleepalarm:track")
                .apply { setReferenceCounted(false); acquire(p.deadline - System.currentTimeMillis() + Planner.MINUTE) }
        }
        val latencyUs = if (inWindow) 1_000_000 else 20_000_000
        val ok = sensors.registerListener(this, sensor, 80_000, latencyUs, handler)
        lastSample = SystemClock.elapsedRealtime()
        log("TRACK_MODE window=$inWindow wakeUpSensor=${wakeUp != null} fifo=${sensor.fifoMaxEventCount} ok=$ok")
    }

    private val checker = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() - lastSample > 2 * CHECK_MS) {
                log("TRACK_STALLED")
                plan?.let { store.event(it.deadline, "stalled") }
                fast = null
            }
            updateMode()
            handler.postDelayed(this, CHECK_MS)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        lastSample = SystemClock.elapsedRealtime()
        // Paketweise gelieferte Werte auf ihre echte Messzeit zurückrechnen.
        val age = (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        val wall = System.currentTimeMillis() - if (age in 0..5 * Planner.MINUTE) age else 0
        meter?.add(event.timestamp, wall, event.values[0], event.values[1], event.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun onEpoch(e: Epoch) {
        val p = plan ?: return
        store.append(p.deadline, NightLog.epoch(e))
        if (p.isTest) log("EPOCH activity=${e.activity}")
        val reason = detector?.add(e)
        if (reason != null) {
            store.event(p.deadline, "smart $reason")
            log("SMART reason=$reason activity=${e.activity} threshold=${detector?.threshold}")
            AlarmEngine.smartRing(this, p.deadline, p.isTest)
            return
        }
        // Akkureserve für das Klingeln behalten.
        val battery = getSystemService(BatteryManager::class.java)
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (!p.isTest && level in 1..MIN_BATTERY && !battery.isCharging) {
            store.event(p.deadline, "battery $level")
            log("TRACK_LOW_BATTERY level=$level")
            saving = true
            pulse?.stop()
            sensors.unregisterListener(this)
            wakeLock?.release(); wakeLock = null
            handler.removeCallbacks(checker)
            return
        }
        updateMode()
        pulse?.poll(e.endMs, e.endMs >= p.windowStart, p.isTest)
    }

    override fun onDestroy() {
        if (running === this) running = null
        sensors.unregisterListener(this)
        handler.post { pulse?.stop() }
        thread.quitSafely()
        wakeLock?.takeIf { it.isHeld }?.release()
        log("TRACK_STOP")
        super.onDestroy()
    }

    companion object {
        private const val CHECK_MS = 60_000L
        private const val MIN_BATTERY = 10

        @Volatile private var running: TrackingService? = null

        /** Ergebnis false: Android hat den Start verweigert. */
        fun sync(c: Context, track: NightPlan?): Boolean {
            // Kein stopService(): Trifft es einen Dienst vor startForeground(), beendet Android die App.
            // Ein gerade erst startender Dienst merkt in onStartCommand selbst, dass er nicht gebraucht wird.
            if (track == null) { running?.stopSelf(); return true }
            try {
                c.startForegroundService(Intent(c, TrackingService::class.java))
                return true
            } catch (e: RuntimeException) { log("TRACK_SERVICE_FAILED ${e.message}"); return false }
        }
    }
}
