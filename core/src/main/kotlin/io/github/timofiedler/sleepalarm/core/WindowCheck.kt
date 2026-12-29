package io.github.timofiedler.sleepalarm.core

/** Erklärt, warum im Weckfenster (nicht) früh geweckt wurde. Funktioniert auch für ältere Aufzeichnungen. */
data class WindowCheck(
    val result: Result,
    val windowMinutes: Int,
    /** Anteil des Weckfensters mit Messwerten in Prozent. */
    val coverage: Int,
    /** Stärkste Bewegung im Weckfenster in mg·s. */
    val strongest: Int,
    /** Wann die heutige Erkennung bei der angegebenen Empfindlichkeit geweckt hätte. */
    val wouldWake: Long?,
    /** Auslöser war allein der Puls, nicht eine Bewegung. */
    val byPulse: Boolean = false,
) {
    enum class Result {
        /** Früh geweckt. */
        EARLY,
        /** Kein Weckfenster eingestellt. */
        OFF,
        /** Zu wenige Messwerte im Fenster, die Messung lief nicht (durchgehend). */
        NO_DATA,
        /** Messung beendet, weil der Akku fast leer war. */
        BATTERY,
        /** Gemessen, aber keine nennenswerte Bewegung. */
        STILL,
        /** Bewegung war da, reichte der Erkennung aber nicht. */
        MISSED,
    }

    companion object {
        fun of(n: NightLog, sensitivity: Sensitivity): WindowCheck {
            val p = n.plan
            val length = p.deadline - p.windowStart
            val epochs = n.epochs.filter { it.endMs > p.windowStart && it.endMs <= p.deadline }
            val early = n.events.any { it.second == "ring SMART" }
            // Früh geweckt endet die Messung mit dem Klingeln
            val until = if (early) n.events.first { it.second == "ring SMART" }.first - p.windowStart else length
            val coverage = if (until <= 0) 0 else (epochs.size * 30_000L * 100 / until).toInt().coerceAtMost(100)
            val would = LightSleepDetector.replay(n, sensitivity)
            val result = when {
                early -> Result.EARLY
                length <= 0 -> Result.OFF
                n.events.any { it.second.startsWith("battery ") && it.first < p.deadline } && coverage < 70 -> Result.BATTERY
                coverage < 70 -> Result.NO_DATA
                would != null -> Result.MISSED
                else -> Result.STILL
            }
            return WindowCheck(result, (length / Planner.MINUTE).toInt(), coverage, (epochs.maxOfOrNull { it.activity } ?: 0f).toInt(), would?.at,
                if (early) n.events.any { it.second == "smart ${Wake.PULSE}" } else would?.byPulse ?: false)
        }
    }
}
