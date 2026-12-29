package io.github.timofiedler.sleepalarm.core

/** Schlafphasen aus der Health-App des Nutzers (über Health Connect), nicht von Pix berechnet. */
enum class Phase4 { AWAKE, REM, LIGHT, DEEP }

data class PhaseBlock(val start: Long, val end: Long, val phase: Phase4)

data class SleepPhases(val blocks: List<PhaseBlock>) {
    fun at(t: Long): Phase4? = blocks.firstOrNull { t >= it.start && t < it.end }?.phase

    /** Minuten je Phase. */
    val minutes: Map<Phase4, Int> get() = Phase4.entries.associateWith { p -> (blocks.filter { it.phase == p }.sumOf { it.end - it.start } / Planner.MINUTE).toInt() }

    fun encode(): String = blocks.joinToString("\n") { "${it.start},${it.end},${it.phase}" }

    companion object {
        fun decode(text: String): SleepPhases = SleepPhases(text.lines().mapNotNull { l ->
            val p = l.split(',')
            val phase = Phase4.entries.firstOrNull { it.name == p.getOrNull(2) } ?: return@mapNotNull null
            PhaseBlock(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toLongOrNull() ?: return@mapNotNull null, phase)
        })
    }
}

/**
 * Vergleicht Pix mit den Phasen der Health-App: Welche Empfindlichkeit hätte in den gespeicherten
 * Nächten am häufigsten früh und außerhalb des Tiefschlafs geweckt?
 */
data class Advice(val nights: Int, val good: Map<Sensitivity, Int>, val deep: Map<Sensitivity, Int>, val best: Sensitivity) {
    companion object {
        const val MIN_NIGHTS = 3

        fun of(nights: List<Pair<NightLog, SleepPhases>>): Advice? {
            // Nur Nächte mit Weckfenster und Phasen, die bis dorthin reichen
            val usable = nights.filter { (n, p) ->
                n.plan.deadline > n.plan.windowStart && p.blocks.isNotEmpty() && p.blocks.maxOf { it.end } > n.plan.windowStart
            }
            if (usable.size < MIN_NIGHTS) return null
            val good = mutableMapOf<Sensitivity, Int>(); val deep = mutableMapOf<Sensitivity, Int>()
            for (s in Sensitivity.entries) {
                val phases = usable.mapNotNull { (n, p) -> LightSleepDetector.replay(n, s)?.let { t -> p.at(t - Planner.MINUTE) } }
                good[s] = phases.count { it != Phase4.DEEP }
                deep[s] = phases.count { it == Phase4.DEEP }
            }
            // Tiefschlaf-Treffer wiegen doppelt; bei Gleichstand die vorsichtigere Einstellung
            val best = Sensitivity.entries.maxBy { good.getValue(it) - 2 * deep.getValue(it) }
            return Advice(usable.size, good, deep, best)
        }
    }
}
