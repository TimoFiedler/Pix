package io.github.timofiedler.sleepalarm.alarm

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.RingReason
import io.github.timofiedler.sleepalarm.log

/** Klingelt: Vibration sofort und zunehmend, der Ton setzt nach der eingestellten Zeit ein. Läuft unabhängig von der Anzeige. */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var ringing = false
    private var player: MediaPlayer? = null
    private var restoreVolume: Int? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var gentle = false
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
        gentle = reason == RingReason.SMART.name
        log("RING_START reason=$reason")
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleepalarm:ring").apply { acquire(RING_TIMEOUT + 60_000) }
        Tone.stopPreview()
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
        val config = Store(this).config
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        if (elapsed >= RING_TIMEOUT) { AlarmEngine.ringTimeout(this); return }
        // Früh geweckt wird sanft gesteigert, zur Weckzeit geht es gleich kräftig los.
        val ramp = elapsed / FULL_AFTER_MS
        Vibration.ring(this, config.vibration, if (gentle) ramp else .5f + ramp)
        if (elapsed >= config.toneDelay * 1000L - 50 && config.sound) sound(elapsed - config.toneDelay * 1000L, config)
        handler.postDelayed(::tick, TICK)
    }

    /** [since] = Zeit seit dem Toneinsatz; der Ton steigert sich in einer Minute zur eingestellten Lautstärke. */
    private fun sound(since: Long, config: AlarmConfig) {
        val volume = (since / 60_000f).coerceIn(0.35f, 1f)
        try {
            player?.let { it.setVolume(volume, volume); return }
            // Weckerlautstärke für die Dauer des Klingelns auf den gewählten Wert bringen; ohne Wahl nie leiser machen.
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val percent = { p: Int -> (max * p + 99) / 100 }
            val wanted = if (config.volume == 0) maxOf(current, percent(AlarmConfig.MIN_VOLUME)) else percent(config.volume)
            if (current != wanted) {
                try {
                    audio.setStreamVolume(AudioManager.STREAM_ALARM, wanted, 0)
                    restoreVolume = current
                } catch (e: SecurityException) { log("VOLUME_FAILED", e) }
            }
            player = Tone.player(this, config.tone, volume)
            log("RING_SOUND tone=${config.tone} volume=$wanted/$max")
        } catch (e: Exception) {
            log("SOUND_FAILED", e)
            player?.release(); player = null
        }
    }

    override fun onDestroy() {
        if (running === this) running = null
        ringing = false
        handler.removeCallbacksAndMessages(null)
        Vibration.cancel(this)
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
        private const val TICK = 5_000L
        private const val FULL_AFTER_MS = 40_000f
        private const val RING_TIMEOUT = 10 * Planner.MINUTE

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
