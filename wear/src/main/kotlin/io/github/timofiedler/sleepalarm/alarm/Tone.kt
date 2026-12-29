package io.github.timofiedler.sleepalarm.alarm

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.core.AlarmTone
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.log

/** Wecktöne liegen in der App, damit sie auch vor der ersten Entsperrung abspielbar sind. */
object Tone {
    private const val PREVIEW_MS = 5_000L
    private val handler = Handler(Looper.getMainLooper())
    private var preview: MediaPlayer? = null

    internal fun resource(t: AlarmTone): Int = when (t) {
        AlarmTone.CLASSIC -> R.raw.tone_classic
        AlarmTone.SUNRISE -> R.raw.tone_sunrise
        AlarmTone.BELLS -> R.raw.tone_bells
        AlarmTone.BIRDS -> R.raw.tone_birds
        AlarmTone.KALIMBA -> R.raw.tone_kalimba
        AlarmTone.DIGITAL -> R.raw.tone_digital
        AlarmTone.WAVES -> R.raw.tone_waves
        AlarmTone.FANFARE -> R.raw.tone_fanfare
    }

    fun player(c: Context, tone: AlarmTone, volume: Float): MediaPlayer = MediaPlayer().apply {
        try {
            setAudioAttributes(Vibration.ALARM_AUDIO)
            c.resources.openRawResourceFd(resource(tone)).use { setDataSource(it) }
            isLooping = true
            setVolume(volume, volume)
            prepare()
            start()
        } catch (e: Exception) { release(); throw e }
    }

    /** Kurz vorhören; der klingelnde Wecker hat Vorrang. Nur vom Haupt-Thread aufrufen. */
    fun preview(c: Context, tone: AlarmTone) {
        stopPreview()
        if (Store(c).state.phase == Phase.RINGING) return
        try {
            preview = player(c, tone, .8f)
            handler.postDelayed(::stopPreview, PREVIEW_MS)
            log("TONE_PREVIEW $tone")
        } catch (e: Exception) { log("SOUND_FAILED", e) }
    }

    fun stopPreview() {
        handler.removeCallbacksAndMessages(null)
        preview?.release()
        preview = null
    }
}
