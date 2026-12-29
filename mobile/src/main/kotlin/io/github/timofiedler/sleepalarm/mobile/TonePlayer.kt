package io.github.timofiedler.sleepalarm.mobile

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.timofiedler.sleepalarm.core.AlarmTone

/** Wecktöne am Handy vorhören, in Medienlautstärke. */
class TonePlayer(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null

    fun play(t: AlarmTone) {
        stop()
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            context.resources.openRawResourceFd(resource(t)).use { p.setDataSource(it) }
            p.isLooping = true
            p.prepare(); p.start()
            player = p
            handler.postDelayed(::stop, 6_000)
        } catch (e: Exception) { p.release(); Log.w(Repo.TAG, "Ton", e) }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }

    companion object {
        fun resource(t: AlarmTone): Int = when (t) {
            AlarmTone.CLASSIC -> R.raw.tone_classic
            AlarmTone.SUNRISE -> R.raw.tone_sunrise
            AlarmTone.BELLS -> R.raw.tone_bells
            AlarmTone.BIRDS -> R.raw.tone_birds
            AlarmTone.KALIMBA -> R.raw.tone_kalimba
            AlarmTone.DIGITAL -> R.raw.tone_digital
            AlarmTone.WAVES -> R.raw.tone_waves
            AlarmTone.FANFARE -> R.raw.tone_fanfare
        }
    }
}
