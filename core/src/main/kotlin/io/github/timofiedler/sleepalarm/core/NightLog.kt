package io.github.timofiedler.sleepalarm.core

/**
 * Textformat einer Nacht, eine Zeile je Ereignis. Anhängen genügt, ein Abbruch zerstört nichts:
 * `N,start,windowStart,deadline,test` / `E,zeit,bewegung` / `H,zeit,puls,schwankung` / `X,zeit,ereignis`
 */
data class NightLog(
    val plan: NightPlan,
    val epochs: List<Epoch>,
    val pulse: List<Pair<Long, Float>>,
    val events: List<Pair<Long, String>>,
) {
    val end: Long
        get() = maxOf(plan.trackStart, epochs.lastOrNull()?.endMs ?: 0, pulse.lastOrNull()?.first ?: 0, events.lastOrNull()?.first ?: 0)

    companion object {
        fun header(p: NightPlan) = "N,${p.trackStart},${p.windowStart},${p.deadline},${p.isTest}"
        fun epoch(e: Epoch) = "E,${e.endMs},${"%.1f".format(java.util.Locale.ROOT, e.activity)}"
        /** [spread] = Streuung innerhalb der Messung; wird für die spätere Abstimmung nur mitgeschrieben. */
        fun pulse(at: Long, bpm: Float, spread: Float = 0f) = "H,$at,${"%.0f,%.1f".format(java.util.Locale.ROOT, bpm, spread)}"
        fun event(at: Long, text: String) = "X,$at,${text.replace('\n', ' ')}"

        /** Unvollständige oder unlesbare Zeilen werden übersprungen. */
        fun parse(text: String): NightLog? {
            var plan: NightPlan? = null
            val e = mutableListOf<Epoch>(); val h = mutableListOf<Pair<Long, Float>>(); val x = mutableListOf<Pair<Long, String>>()
            for (line in text.lineSequence()) {
                val p = line.split(',', limit = 5)
                val t = p.getOrNull(1)?.toLongOrNull() ?: continue
                val v = p.getOrNull(2) ?: continue
                when (p[0]) {
                    "N" -> plan = NightPlan(t, v.toLongOrNull() ?: continue, p.getOrNull(3)?.toLongOrNull() ?: continue, p.getOrNull(4).toBoolean())
                    "E" -> e += Epoch(t, v.toFloatOrNull() ?: continue)
                    "H" -> h += t to (v.toFloatOrNull() ?: continue)
                    "X" -> x += t to line.split(',', limit = 3)[2]
                }
            }
            return plan?.let { NightLog(it, e, h, x) }
        }
    }
}
