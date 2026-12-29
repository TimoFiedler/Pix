package io.github.timofiedler.sleepalarm.core

/** Zeiten in ms und Stärken 0..255, beginnend mit einer Pause der Länge 0. Endet immer mit einer Pause. */
class VibrationPattern(val timings: LongArray, val amplitudes: IntArray) {
    val duration: Long get() = timings.sum()

    /** Verlauf als Stärken 0..1 in [count] gleich langen Schritten, zum Zeichnen. */
    fun shape(count: Int): List<Float> = (0 until count).map { i ->
        val at = duration * (2 * i + 1) / (2 * count)
        var t = 0L
        val k = timings.indices.first { t += timings[it]; at < t }
        amplitudes[k] / 255f
    }

    fun times(n: Int): VibrationPattern =
        VibrationPattern(LongArray(timings.size * n) { timings[it % timings.size] }, IntArray(amplitudes.size * n) { amplitudes[it % amplitudes.size] })

    companion object {
        /** [level] 0..1: Steigerung während des Klingelns. */
        fun of(style: VibrationStyle, level: Float): VibrationPattern {
            val l = level.coerceIn(0f, 1f)
            fun mix(from: Int, to: Int) = (from + (to - from) * l).toInt()
            /** Paare aus Dauer und Anteil der Stärke [a]. */
            fun build(a: Int, vararg steps: Pair<Int, Float>) = VibrationPattern(
                longArrayOf(0) + steps.map { it.first.toLong() }, intArrayOf(0) + steps.map { (a * it.second).toInt().coerceIn(0, 255) },
            )
            return when (style) {
                VibrationStyle.SOFT -> build(mix(90, 200), 120 to .5f, 120 to .75f, 200 to 1f, 900 to 0f)
                VibrationStyle.STRONG -> mix(500, 900).let { on -> build(mix(200, 255), on to 1f, 150 to 0f, on to 1f, 450 to 0f) }
                VibrationStyle.HEARTBEAT -> build(mix(170, 255), 140 to .75f, 110 to 0f, 260 to 1f, 640 to 0f)
                VibrationStyle.WAVE -> build(mix(150, 255), 150 to .25f, 150 to .5f, 150 to .75f, 250 to 1f, 150 to .75f, 150 to .5f, 150 to .25f, 350 to 0f)
                VibrationStyle.KNOCK -> build(mix(190, 255), 80 to 1f, 120 to 0f, 80 to 1f, 120 to 0f, 80 to 1f, 700 to 0f)
                VibrationStyle.CLIMB -> build(mix(170, 255), 120 to .4f, 130 to 0f, 180 to .6f, 130 to 0f, 260 to .8f, 130 to 0f, 500 to 1f, 600 to 0f)
                VibrationStyle.RAPID -> build(mix(180, 255), *(1..5).flatMap { listOf(90 to 1f, 70 to 0f) }.toTypedArray(), 400 to 0f)
                VibrationStyle.SOS -> build(mix(190, 255), *(List(3) { 130 } + List(3) { 380 } + List(3) { 130 }).flatMap { listOf(it to 1f, 130 to 0f) }.toTypedArray(), 900 to 0f)
            }
        }
    }
}
