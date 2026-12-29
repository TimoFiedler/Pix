package io.github.timofiedler.sleepalarm.core

/** Weckmoment und Grund, z. B. "moves=2" oder "pulse". */
data class Wake(val at: Long, val reason: String) {
    val byPulse: Boolean get() = reason == PULSE

    companion object { const val PULSE = "pulse" }
}

/**
 * Entscheidet im Weckfenster, ob jetzt ein guter Moment ist. Grundlage: Im Tiefschlaf liegt man
 * fast reglos, Bewegungen häufen sich im leichten Schlaf und beim Aufwachen.
 *
 * Alle Stellschrauben stehen in [Tuning]; docs/FEINABSTIMMUNG.md erklärt sie.
 */
class LightSleepDetector(private val plan: NightPlan, private val sensitivity: Sensitivity, private val tuning: Tuning = Tuning()) {

    data class Tuning(
        /** Ab so viel Bewegung (mg·s je Abschnitt) zählt ein Abschnitt als bewegt. */
        val thresholdLow: Float = 150f,
        val thresholdMedium: Float = 60f,
        val thresholdHigh: Float = 25f,
        /** Unruhige Schläfer: Die Schwelle steigt auf dieses Vielfache des eigenen Medians. */
        val baselineFactor: Float = 3f,
        /** So lange zählen bewegte Abschnitte zusammen. */
        val lookBackMs: Long = 10 * Planner.MINUTE,
        /** So viele bewegte Abschnitte werden zu Beginn des Fensters verlangt. */
        val movesNeeded: Int = 2,
        /** Ab diesem Anteil des Fensters genügt eine Bewegung. */
        val singleFromLow: Float = 2 / 3f,
        val singleFromMedium: Float = 1 / 3f,
        val singleFromHigh: Float = 0f,
        /** Um diesen Anteil sinkt die Schwelle bis zum Ende des Fensters, damit auch kleine Regungen zählen. */
        val easing: Float = .75f,
        /** Tiefer sinkt die Schwelle nie; darunter liegt nur Sensorrauschen. */
        val floor: Float = 8f,
        /** Ein Lagewechsel, der die Schwelle so weit übertrifft, genügt allein (außer bei niedriger Empfindlichkeit). */
        val strongFactor: Float = 5f,
        /** Pulsanstieg gegenüber dem Nachtmittel, der eine Bewegung ersetzt. */
        val hrRiseBpm: Float = 4f,
        val hrRiseShare: Float = 0.08f,
        val hrMaxAgeMs: Long = 6 * Planner.MINUTE,
        val hrMinValues: Int = 3,
        /** Nur Werte, die mindestens so alt sind, gelten als Vergleich; sonst zieht der Anstieg das Mittel mit hoch. */
        val hrBaselineGapMs: Long = 10 * Planner.MINUTE,
        /** So viele Messungen in Folge müssen erhöht sein, damit der Puls allein weckt. */
        val hrSustained: Int = 3,
    )

    private val base = when (sensitivity) {
        Sensitivity.LOW -> tuning.thresholdLow
        Sensitivity.MEDIUM -> tuning.thresholdMedium
        Sensitivity.HIGH -> tuning.thresholdHigh
    }
    private val history = ArrayDeque<Epoch>()
    private val pulse = ArrayDeque<Pair<Long, Float>>()

    val threshold: Float
        get() {
            if (plan.isTest || history.size < 20) return base
            val sorted = history.map { it.activity }.sorted()
            return maxOf(base, sorted[sorted.size / 2] * tuning.baselineFactor)
        }

    fun addPulse(atMs: Long, bpm: Float) {
        pulse += atMs to bpm
        while (pulse.isNotEmpty() && pulse.first().first < atMs - Planner.BASELINE) pulse.removeFirst()
    }

    /** Anstieg, ab dem der Puls als erhöht gilt; null ohne genügend Vergleichswerte aus der Zeit davor. */
    private fun raisedFrom(now: Long): Float? {
        // Am besten die Zeit vor dem Fenster: Im Fenster kommt jede Minute ein Wert, die würden sie überstimmen.
        val older = pulse.filter { it.first < now - tuning.hrBaselineGapMs }
        val before = (older.filter { it.first <= plan.windowStart }.takeIf { it.size >= tuning.hrMinValues } ?: older).map { it.second }.sorted()
        if (before.size < tuning.hrMinValues) return null
        val median = before[before.size / 2]
        return median + maxOf(tuning.hrRiseBpm, median * tuning.hrRiseShare)
    }

    private fun recent(now: Long) = pulse.filter { it.first > now - tuning.hrMaxAgeMs }.map { it.second }

    /** Aktueller Puls deutlich über dem Mittel der Nacht? Genügt zusammen mit einer Bewegung. */
    fun pulseRaised(now: Long): Boolean {
        val limit = raisedFrom(now) ?: return false
        val r = recent(now).sorted()
        return r.isNotEmpty() && r[r.size / 2] >= limit
    }

    /** Mehrere Messungen hintereinander erhöht: Das spricht auch ohne Bewegung gegen Tiefschlaf. */
    fun pulseStaysRaised(now: Long): Boolean {
        val limit = raisedFrom(now) ?: return false
        val r = recent(now).takeLast(tuning.hrSustained)
        return r.size == tuning.hrSustained && r.all { it >= limit }
    }

    /** Neuen Abschnitt aufnehmen. Ergebnis: Grund zum Wecken oder null. */
    fun add(e: Epoch): String? {
        history += e
        while (history.first().endMs < e.endMs - Planner.BASELINE) history.removeFirst()
        if (e.endMs < plan.windowStart || e.endMs >= plan.deadline) return null
        // Nur wecken, wenn gerade eben Bewegung war, nicht wegen einer alten.
        val full = threshold
        val progress = (e.endMs - plan.windowStart).toFloat() / (plan.deadline - plan.windowStart)
        val limit = if (plan.isTest) full else maxOf(tuning.floor, full * (1 - tuning.easing * progress))
        val singleFrom = when (sensitivity) {
            Sensitivity.LOW -> tuning.singleFromLow
            Sensitivity.MEDIUM -> tuning.singleFromMedium
            Sensitivity.HIGH -> tuning.singleFromHigh
        }
        if (e.activity < limit) {
            // Ohne Bewegung nur bei anhaltend erhöhtem Puls, und nicht gleich zu Beginn des Fensters.
            val pulseAlone = !plan.isTest && sensitivity != Sensitivity.LOW && progress >= singleFrom && pulseStaysRaised(e.endMs)
            return if (pulseAlone) Wake.PULSE else null
        }
        if (plan.isTest) return "test-move"
        val moves = history.count { it.endMs > e.endMs - tuning.lookBackMs && it.activity >= limit }
        return when {
            moves >= tuning.movesNeeded -> "moves=$moves"
            pulseRaised(e.endMs) -> "move+pulse"
            sensitivity != Sensitivity.LOW && e.activity >= full * tuning.strongFactor -> "strong-move"
            progress >= singleFrom -> "single-move"
            else -> null
        }
    }

    companion object {
        /** Spielt eine aufgezeichnete Nacht durch: Wann hätte diese Erkennung geweckt? */
        fun replay(n: NightLog, sensitivity: Sensitivity, tuning: Tuning = Tuning()): Wake? {
            val d = LightSleepDetector(n.plan, sensitivity, tuning)
            var next = 0
            for (e in n.epochs) {
                while (next < n.pulse.size && n.pulse[next].first <= e.endMs) n.pulse[next++].let { d.addPulse(it.first, it.second) }
                d.add(e)?.let { return Wake(e.endMs, it) }
            }
            return null
        }
    }
}
