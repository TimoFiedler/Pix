package io.github.timofiedler.sleepalarm.alarm

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.log

/** Vibrationsmuster. Laufen als Wecker, also auch bei "Nicht stören" und aus dem Hintergrund. */
object Vibration {
    /** Zeiten in ms und Stärken 0..255, abwechselnd Pause und Vibration. */
    class Pattern(val timings: LongArray, val amplitudes: IntArray)

    /** [level] 0..1: Steigerung während des Klingelns. */
    fun pattern(style: VibrationStyle, level: Float): Pattern {
        fun mix(from: Int, to: Int) = (from + (to - from) * level.coerceIn(0f, 1f)).toInt()
        return when (style) {
            VibrationStyle.SOFT -> mix(90, 200).let { a ->
                Pattern(longArrayOf(0, 120, 120, 200, 900), intArrayOf(0, a / 2, a * 3 / 4, a, 0))
            }
            VibrationStyle.STRONG -> mix(200, 255).let { a ->
                val on = mix(500, 900).toLong()
                Pattern(longArrayOf(0, on, 150, on, 450), intArrayOf(0, a, 0, a, 0))
            }
            VibrationStyle.HEARTBEAT -> mix(170, 255).let { a ->
                Pattern(longArrayOf(0, 140, 110, 260, 640), intArrayOf(0, a * 3 / 4, 0, a, 0))
            }
        }
    }

    /** Vibriert bis [cancel]. */
    fun ring(c: Context, style: VibrationStyle, level: Float) = play(c, pattern(style, level), repeat = true)

    /** Probe: dreimal das Muster in mittlerer Stärke. */
    fun preview(c: Context, style: VibrationStyle) {
        // Würde die Weckvibration ersetzen und die Uhr danach kurz verstummen lassen.
        if (Store(c).state.phase == Phase.RINGING) return
        val p = pattern(style, .5f)
        play(c, Pattern(p.timings + p.timings + p.timings, p.amplitudes + p.amplitudes + p.amplitudes), repeat = false)
    }

    fun cancel(c: Context) = vibrator(c).cancel()

    private fun vibrator(c: Context): Vibrator = c.getSystemService(Vibrator::class.java)

    private fun play(c: Context, p: Pattern, repeat: Boolean) {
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
