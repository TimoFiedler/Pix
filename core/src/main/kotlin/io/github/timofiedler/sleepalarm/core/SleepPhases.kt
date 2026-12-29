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
data class Advice(
    val nights: Int,
    /** Nächte, für die sich eine Einstellung überhaupt beurteilen lässt. */
    val known: Map<Sensitivity, Int>,
    val good: Map<Sensitivity, Int>,
    val deep: Map<Sensitivity, Int>,
    /** null: Keine Einstellung hätte überwiegend gut geweckt, also kein Vorschlag. */
    val best: Sensitivity?,
) {
    companion object {
        const val MIN_NIGHTS = 3

        /** Nacht mit genügend Messwerten im Weckfenster und Phasen, die bis dorthin reichen. */
        private fun usable(n: NightLog, p: SleepPhases): Boolean =
            WindowCheck.of(n, Sensitivity.MEDIUM).result in setOf(WindowCheck.Result.EARLY, WindowCheck.Result.STILL, WindowCheck.Result.MISSED) &&
                p.blocks.isNotEmpty() && p.blocks.maxOf { it.end } > n.plan.windowStart

        fun usable(nights: List<Pair<NightLog, SleepPhases>>): Int = nights.count { usable(it.first, it.second) }

        fun of(nights: List<Pair<NightLog, SleepPhases>>): Advice? {
            val used = nights.filter { usable(it.first, it.second) }
            if (used.size < MIN_NIGHTS) return null
            val known = mutableMapOf<Sensitivity, Int>(); val good = mutableMapOf<Sensitivity, Int>(); val deep = mutableMapOf<Sensitivity, Int>()
            for (s in Sensitivity.entries) {
                var k = 0; var g = 0; var d = 0
                for ((n, p) in used) {
                    val wake = LightSleepDetector.replay(n, s)
                    // Früh geweckt endet die Aufzeichnung. Ob eine trägere Einstellung später geklingelt hätte, ist unbekannt.
                    if (wake == null && n.events.any { it.second == "ring SMART" }) continue
                    k++
                    if (wake != null) if (p.at(wake.at - Planner.MINUTE) == Phase4.DEEP) d++ else g++
                }
                known[s] = k; good[s] = g; deep[s] = d
            }
            // Tiefschlaf-Treffer wiegen doppelt; bei Gleichstand gewinnt die vorsichtigere Einstellung
            fun score(s: Sensitivity) = (good.getValue(s) - 2f * deep.getValue(s)) / known.getValue(s)
            val best = Sensitivity.entries.filter { known.getValue(it) >= MIN_NIGHTS && score(it) > 0 }.maxByOrNull(::score)
            return Advice(used.size, known, good, deep, best)
        }
    }
}
