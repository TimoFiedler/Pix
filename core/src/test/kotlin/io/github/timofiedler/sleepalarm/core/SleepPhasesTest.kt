package io.github.timofiedler.sleepalarm.core

import org.junit.Assert.*
import org.junit.Test

class SleepPhasesTest {
    private val min = Planner.MINUTE
    private val plan = NightPlan(0, 90 * min, 120 * min, false)

    /** Ruhige Nacht mit Bewegungen zu den genannten Minuten. */
    private fun night(vararg moves: Pair<Int, Float>) = NightLog(plan, (1..240).map { i ->
        Epoch(i * 30_000L, moves.firstOrNull { it.first * 2 == i }?.second ?: 2f)
    }, emptyList(), emptyList())

    private fun phases(vararg p: Triple<Int, Int, Phase4>) = SleepPhases(p.map { PhaseBlock(it.first * min, it.second * min, it.third) })

    @Test fun `Speichern, Lesen und Nachschlagen`() {
        val p = phases(Triple(0, 60, Phase4.DEEP), Triple(60, 80, Phase4.REM))
        assertEquals(p, SleepPhases.decode(p.encode())); assertEquals(Phase4.DEEP, p.at(59 * min)); assertEquals(Phase4.REM, p.at(60 * min)); assertNull(p.at(80 * min))
        assertEquals(60, p.minutes[Phase4.DEEP]); assertEquals(0, p.minutes[Phase4.AWAKE])
        assertTrue(SleepPhases.decode("Müll\n1,2\nx,y,DEEP\n").blocks.isEmpty())
    }

    @Test fun `Rat erst ab drei brauchbaren Naechten`() {
        val good = night(95 to 40f, 97 to 40f) to phases(Triple(0, 120, Phase4.LIGHT))
        assertNull(Advice.of(listOf(good, good)))
        assertNull("Phasen enden vor dem Fenster", Advice.of(List(3) { good.first to phases(Triple(0, 80, Phase4.LIGHT)) }))
        // Kleine Bewegungen im leichten Schlaf: nur "hoch" nutzt sie
        val a = Advice.of(List(3) { good })!!
        assertEquals(3, a.nights); assertEquals(Sensitivity.HIGH, a.best); assertEquals(3, a.good[Sensitivity.HIGH]); assertEquals(0, a.good[Sensitivity.LOW])
    }

    @Test fun `Wecken im Tiefschlaf spricht gegen die Einstellung`() {
        val n = night(93 to 30f, 118 to 400f) to phases(Triple(0, 110, Phase4.DEEP), Triple(110, 120, Phase4.LIGHT))
        val a = Advice.of(List(4) { n })!!
        assertEquals(4, a.deep[Sensitivity.HIGH]); assertEquals(Sensitivity.LOW, a.best); assertEquals(4, a.good[Sensitivity.LOW])
    }

    private val light = phases(Triple(0, 120, Phase4.LIGHT))

    @Test fun `ohne Treffer kein Vorschlag`() {
        val a = Advice.of(List(3) { night() to light })!!
        assertNull(a.best); assertEquals(3, a.known[Sensitivity.LOW]); assertEquals(0, a.good[Sensitivity.HIGH])
    }

    @Test fun `frueh beendete Naechte sagen nichts ueber traegere Einstellungen`() {
        val n = night(95 to 40f, 97 to 40f).let { it.copy(epochs = it.epochs.filter { e -> e.endMs <= 97 * min }, events = listOf(97 * min to "ring SMART")) }
        val a = Advice.of(List(3) { n to light })!!
        assertEquals(0, a.known[Sensitivity.LOW]); assertEquals(0, a.known[Sensitivity.MEDIUM]); assertEquals(3, a.known[Sensitivity.HIGH]); assertEquals(Sensitivity.HIGH, a.best)
    }

    @Test fun `Naechte ohne Messwerte im Fenster zaehlen nicht`() {
        val good = night(95 to 40f, 97 to 40f) to light
        val cut = night().let { it.copy(epochs = it.epochs.take(100), events = listOf(50 * min to "battery 9")) } to light
        assertNull(Advice.of(listOf(good, cut, cut))); assertEquals(1, Advice.usable(listOf(good, cut, cut)))
    }
}
