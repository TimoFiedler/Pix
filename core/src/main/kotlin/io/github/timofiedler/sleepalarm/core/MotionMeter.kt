package io.github.timofiedler.sleepalarm.core

import kotlin.math.exp
import kotlin.math.sqrt

/** Bewegungsmenge eines Zeitabschnitts in mg·s (Milli-g mal Sekunden über der Rauschschwelle). */
data class Epoch(val endMs: Long, val activity: Float)

/**
 * Verdichtet Beschleunigungswerte zu Abschnitten. Gemessen wird die Abweichung vom gleitenden
 * Mittel je Achse: Das entfernt die Schwerkraft und erfasst auch ein Drehen des Handgelenks.
 */
class MotionMeter(private val epochMs: Long, private val onEpoch: (Epoch) -> Unit) {
    private val mean = FloatArray(3)
    private var lastNs = 0L
    private var epochStart = 0L
    private var sum = 0.0

    /** [tNs] monotone Sensorzeit, [wallMs] passende Uhrzeit, Werte in m/s². */
    fun add(tNs: Long, wallMs: Long, x: Float, y: Float, z: Float) {
        val dt = (tNs - lastNs) / 1e9
        if (lastNs == 0L || dt <= 0 || dt > MAX_GAP_S) {
            // Erster Wert oder Messlücke: neu ansetzen, sonst sähe die Lücke wie eine Bewegung aus.
            mean[0] = x; mean[1] = y; mean[2] = z
            lastNs = tNs
            if (epochStart == 0L || wallMs - epochStart > epochMs * 2 || wallMs < epochStart) { epochStart = wallMs; sum = 0.0 }
            return
        }
        lastNs = tNs
        val a = (1 - exp(-dt / TAU_S)).toFloat()
        val dx = x - mean[0]; val dy = y - mean[1]; val dz = z - mean[2]
        mean[0] += a * dx; mean[1] += a * dy; mean[2] += a * dz
        val mg = sqrt(dx * dx + dy * dy + dz * dz) / G * 1000
        if (mg > NOISE_MG) sum += (mg - NOISE_MG) * dt
        if (wallMs - epochStart >= epochMs) {
            onEpoch(Epoch(wallMs, sum.toFloat()))
            epochStart = wallMs
            sum = 0.0
        }
    }

    private companion object {
        const val G = 9.80665f
        const val TAU_S = 1.0
        const val NOISE_MG = 20f
        const val MAX_GAP_S = 5.0
    }
}
