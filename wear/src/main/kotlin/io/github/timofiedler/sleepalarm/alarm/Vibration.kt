package io.github.timofiedler.sleepalarm.alarm

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.VibrationPattern
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.log

/** Vibrationsmuster. Laufen als Wecker, also auch bei "Nicht stören" und aus dem Hintergrund. */
object Vibration {
    /** Vibriert bis [cancel]. */
    fun ring(c: Context, style: VibrationStyle, level: Float) = play(c, VibrationPattern.of(style, level), repeat = true)

    /** Probe: rund vier Sekunden in mittlerer Stärke. */
    fun preview(c: Context, style: VibrationStyle) {
        // Würde die Weckvibration ersetzen und die Uhr danach kurz verstummen lassen.
        if (Store(c).state.phase == Phase.RINGING) return
        val p = VibrationPattern.of(style, .6f)
        play(c, p.times((4_000 / p.duration).toInt().coerceIn(1, 3)), repeat = false)
    }

    fun cancel(c: Context) = vibrator(c).cancel()

    private fun vibrator(c: Context): Vibrator = c.getSystemService(Vibrator::class.java)

    private fun play(c: Context, p: VibrationPattern, repeat: Boolean) {
        val v = vibrator(c)
        val index = if (repeat) 0 else -1
        try {
            // Ohne Stärkeregelung zählen die Zeiten abwechselnd als aus/an; das passt nur für Muster mit
            // echten Pausen, deshalb dort aus den Stärken abgeleitet.
            val effect = if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(p.timings, p.amplitudes, index)
            else VibrationEffect.createWaveform(p.timings, p.amplitudes.map { if (it > 0) VibrationEffect.DEFAULT_AMPLITUDE else 0 }.toIntArray(), index)
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            else @Suppress("DEPRECATION") v.vibrate(effect, ALARM_AUDIO)
        } catch (e: RuntimeException) { log("VIBRATE_FAILED", e) }
    }

    val ALARM_AUDIO: AudioAttributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    }
}
