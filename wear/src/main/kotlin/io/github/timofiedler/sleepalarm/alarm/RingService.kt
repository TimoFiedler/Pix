package io.github.timofiedler.sleepalarm.alarm

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.ServiceCompat
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.RingReason
import io.github.timofiedler.sleepalarm.log

/** Klingelt: Vibration sofort und zunehmend, Ton nach [SOUND_DELAY]. Läuft unabhängig von der Anzeige. */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var ringing = false
    private var player: MediaPlayer? = null
    private var restoreVolume: Int? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Immer zuerst in den Vordergrund, sonst beendet Android den Dienst.
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        try {
            ServiceCompat.startForeground(this, Notifications.RING_ID, Notifications.ringing(this), type)
        } catch (e: RuntimeException) {
            log("RING_FOREGROUND_FAILED", e) // trotzdem klingeln, solange der Prozess lebt
        }
        running = this
        when (intent?.action) {
            ACTION_DISMISS -> { AlarmEngine.dismiss(this); return START_NOT_STICKY }
            ACTION_SNOOZE -> { AlarmEngine.snooze(this); return START_NOT_STICKY }
        }
        if (Store(this).state.phase != Phase.RINGING) {
            // Von Android neu gestartet, obwohl inzwischen ausgeschaltet wurde.
            stopSelf()
            return START_NOT_STICKY
        }
        begin(intent?.getStringExtra(EXTRA_REASON) ?: RingReason.RESUMED.name)
        return START_STICKY
    }

    private fun begin(reason: String) {
        if (ringing) return
        ringing = true
        startedAt = SystemClock.elapsedRealtime()
        log("RING_START reason=$reason")
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleepalarm:ring").apply { acquire(RING_TIMEOUT + 60_000) }
        wakeScreen()
        tick()
        try {
            startActivity(Notifications.ringActivityIntent(this))
        } catch (e: RuntimeException) {
            log("RING_ACTIVITY_FAILED", e) // Anzeige kommt dann über die Benachrichtigung
        }
    }

    /** Display einschalten: Der Weckbildschirm erscheint sonst je nach Uhr erst nach einer Berührung. */
    @Suppress("DEPRECATION") // Der vorgesehene Weg (turnScreenOn) greift erst, wenn die Anzeige schon läuft.
    private fun wakeScreen() {
        try {
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "sleepalarm:screen")
                .acquire(30_000)
        } catch (e: RuntimeException) { log("SCREEN_FAILED", e) }
    }

    /** Alle [TICK] erneut vibrieren: Fremde Vibrationen oder das System können unsere sonst dauerhaft beenden. */
    private fun tick() {
        if (!ringing) return
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        if (elapsed >= RING_TIMEOUT) { AlarmEngine.ringTimeout(this); return }
        vibrate((elapsed / 1000f / FULL_AFTER_S).coerceIn(0f, 1f))
        if (elapsed >= SOUND_DELAY - 50 && Store(this).config.sound) sound(elapsed)
        handler.postDelayed(::tick, TICK)
    }

    private fun vibrate(level: Float) {
        val amp = (110 + 145 * level).toInt()
        val on = (300 + 400 * level).toLong()
        val timings = longArrayOf(0, on, 150, on, 700)
        val effect = if (vibrator.hasAmplitudeControl())
            VibrationEffect.createWaveform(timings, intArrayOf(0, amp, 0, amp, 0), 0)
        else VibrationEffect.createWaveform(timings, 0)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION") vibrator.vibrate(effect, ALARM_AUDIO)
            }
        } catch (e: RuntimeException) { log("VIBRATE_FAILED", e) }
    }

    private fun sound(elapsed: Long) {
        val volume = ((elapsed - SOUND_DELAY) / 60_000f).coerceIn(0.25f, 1f)
        try {
            player?.let { it.setVolume(volume, volume); return }
            // Stummgeschaltete Weckerlautstärke für die Dauer des Klingelns anheben.
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (current < max * 7 / 10) {
                try {
                    audio.setStreamVolume(AudioManager.STREAM_ALARM, max * 7 / 10, 0)
                    restoreVolume = current
                } catch (e: SecurityException) { log("VOLUME_FAILED", e) }
            }
            player = MediaPlayer().apply {
                setAudioAttributes(ALARM_AUDIO)
                resources.openRawResourceFd(R.raw.alarm).use { setDataSource(it) }
                isLooping = true
                setVolume(volume, volume)
                prepare()
                start()
            }
            log("RING_SOUND")
        } catch (e: Exception) {
            log("SOUND_FAILED", e)
            player?.release(); player = null
        }
    }

    override fun onDestroy() {
        if (running === this) running = null
        ringing = false
        handler.removeCallbacksAndMessages(null)
        vibrator.cancel()
        player?.release()
        restoreVolume?.let { runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } }
        wakeLock?.takeIf { it.isHeld }?.release()
        log("RING_STOP")
        super.onDestroy()
    }

    companion object {
        const val ACTION_DISMISS = "dismiss"
        const val ACTION_SNOOZE = "snooze"
        private const val EXTRA_REASON = "reason"
        private const val TICK = 10_000L
        private const val SOUND_DELAY = 20_000L
        private const val FULL_AFTER_S = 60f
        private const val RING_TIMEOUT = 10 * Planner.MINUTE
        private val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

        @Volatile private var running: RingService? = null

        /** Ergebnis false: Android hat den Start verweigert. */
        fun start(c: Context, reason: RingReason): Boolean {
            val i = Intent(c, RingService::class.java).putExtra(EXTRA_REASON, reason.name)
            try {
                c.startForegroundService(i)
                return true
            } catch (e: RuntimeException) {
                // Vollbild-Benachrichtigung als Ersatz, bis der nächste Versuch klappt.
                log("RING_SERVICE_FAILED", e)
                runCatching {
                    c.getSystemService(NotificationManager::class.java).notify(Notifications.RING_ID, Notifications.ringing(c))
                }
                return false
            }
        }

        fun stop(c: Context) {
            // Kein stopService(): Trifft es einen Dienst vor startForeground(), beendet Android die App.
            // Ein gerade erst startender Dienst prüft in onStartCommand selbst, ob er noch gebraucht wird.
            running?.stopSelf()
            c.getSystemService(NotificationManager::class.java).cancel(Notifications.RING_ID)
        }
    }
}
