package io.github.timofiedler.sleepalarm.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class DetectionTest {
    private val min = Planner.MINUTE
    private val plan = NightPlan(0, 90 * min, 120 * min, false)
    private fun detector(s: Sensitivity = Sensitivity.MEDIUM) = LightSleepDetector(plan, s)
    private fun e(minute: Double, activity: Float) = Epoch((minute * min).toLong(), activity)

    /** Simuliert [seconds] Sekunden bei 12,5 Hz und liefert die Abschnitte. */
    private fun meter(seconds: Int, signal: (Double) -> Triple<Double, Double, Double>): List<Epoch> {
        val out = mutableListOf<Epoch>()
        val m = MotionMeter(30_000) { out += it }
        for (i in 1..(seconds * 25 / 2)) {
            val t = i * 0.08
            val (x, y, z) = signal(t)
            m.add((t * 1e9).toLong(), 1_000_000 + (t * 1000).toLong(), x.toFloat(), y.toFloat(), z.toFloat())
        }
        return out
    }

    @Test fun `Stillliegen mit Sensorrauschen ergibt keine Bewegung`() {
        val r = Random(1)
        val out = meter(301) { Triple(r.nextDouble(-.05, .05), r.nextDouble(-.05, .05), 9.81 + r.nextDouble(-.05, .05)) }
        assertTrue(out.size in 9..10); assertTrue(out.all { it.activity < 5 })
    }

    @Test fun `Umdrehen und Zucken werden erkannt`() {
        val turn = meter(61) { t -> if (t < 40) Triple(0.0, 0.0, 9.81) else Triple(9.81, 0.0, 0.0) }
        assertTrue(turn[0].activity < 5); assertTrue("war ${turn[1].activity}", turn[1].activity > 500)
        val twitch = meter(61) { t -> Triple(if (t in 40.0..40.8) 3.0 else 0.0, 0.0, 9.81) }
        assertTrue("war ${twitch[1].activity}", twitch[1].activity in 60f..500f)
    }

    @Test fun `Messluecke zaehlt nicht als Bewegung`() {
        val out = mutableListOf<Epoch>()
        val m = MotionMeter(30_000) { out += it }
        var t = 0L
        repeat(400) { t += 80; m.add(t * 1_000_000, t, 0f, 0f, 9.81f) }
        t += 60_000
        repeat(400) { t += 80; m.add(t * 1_000_000, t, 9.81f, 0f, 0f) }
        assertTrue(out.isNotEmpty()); assertTrue(out.all { it.activity < 5 })
    }

    @Test fun `vor dem Fenster und nach der Deadline wird nie geweckt`() {
        val d = detector()
        for (i in 1..179) assertNull(d.add(e(i * .5, 500f)))
        assertNull(d.add(e(120.0, 5000f)))
    }

    @Test fun `ruhiger Schlaf im Fenster weckt nicht`() {
        val d = detector()
        for (i in 1..239) assertNull(d.add(e(i * .5, 3f)))
    }

    @Test fun `zwei Bewegungen in zehn Minuten wecken, eine einzelne frueh nicht`() {
        val d = detector()
        for (i in 1..183) d.add(e(i * .5, 2f))
        assertNull(d.add(e(92.0, 200f)))
        assertNull(d.add(e(92.5, 2f)))
        assertEquals("moves=2", d.add(e(97.0, 200f)))
        // Mehr als zehn Minuten auseinander zählen sie nicht zusammen
        val far = detector(Sensitivity.LOW)
        assertNull(far.add(e(91.0, 200f))); assertNull(far.add(e(102.0, 200f)))
    }

    @Test fun `ab wann eine Bewegung genuegt, haengt von der Empfindlichkeit ab`() {
        assertNull(detector(Sensitivity.LOW).add(e(109.0, 200f)))
        assertEquals("single-move", detector(Sensitivity.LOW).add(e(110.0, 200f)))
        assertNull("mittel: im ersten Drittel braucht es zwei", detector().add(e(99.0, 200f)))
        assertEquals("single-move", detector().add(e(100.5, 200f)))
        assertEquals("hoch: sofort", "single-move", detector(Sensitivity.HIGH).add(e(91.0, 50f)))
    }

    @Test fun `Empfindlichkeit aendert die Schwelle`() {
        // Gleiche Bewegung kurz nach Fensterbeginn, jeweils zweimal
        fun twice(s: Sensitivity, a: Float) = detector(s).run { add(e(91.0, a)); add(e(93.0, a)) }
        assertNull(twice(Sensitivity.LOW, 100f)); assertNotNull(twice(Sensitivity.MEDIUM, 100f))
        assertNull(twice(Sensitivity.MEDIUM, 40f)); assertNotNull(twice(Sensitivity.HIGH, 40f))
    }

    @Test fun `gegen Ende zaehlen auch kleine Regungen, Rauschen nie`() {
        assertNull(detector().add(e(101.0, 25f)))
        assertEquals("single-move", detector().add(e(118.0, 25f)))
        for (s in Sensitivity.entries) assertNull(detector(s).add(e(119.5, 6f)))
    }

    @Test fun `ein deutlicher Lagewechsel genuegt sofort`() {
        assertEquals("strong-move", detector().add(e(91.0, 400f)))
        assertNull("niedrige Empfindlichkeit bleibt vorsichtig", detector(Sensitivity.LOW).add(e(91.0, 900f)))
    }

    /** Zufällige Nächte mit angenommener Bewegungshäufigkeit, keine echten Daten: sichert die Trefferquote ab. */
    @Test fun `ruhige Schlaefer werden meistens frueh geweckt`() {
        val r = Random(7)
        val hits = (1..2000).count {
            val d = detector()
            (161..239).any { i ->
                var a = r.nextFloat() * 3
                if (r.nextInt(60) == 0) a += 150 + r.nextFloat() * 550 // 2 Lagewechsel je Stunde
                if (r.nextInt(24) == 0) a += 10 + r.nextFloat() * 60 // 5 kleine Regungen je Stunde
                d.add(e(i * .5, a)) != null
            }
        }
        assertTrue("nur $hits von 2000", hits > 1600)
    }

    private fun logged(epochs: List<Epoch>, vararg events: Pair<Long, String>) = NightLog(plan, epochs, emptyList(), events.toList())
    private val calm = (1..240).map { e(it * .5, 2f) }

    @Test fun `Erklaerung nennt den Grund`() {
        fun check(n: NightLog) = WindowCheck.of(n, Sensitivity.MEDIUM)
        val still = check(logged(calm)); assertEquals(WindowCheck.Result.STILL, still.result); assertEquals(100, still.coverage); assertEquals(2, still.strongest)
        // Eine Bewegung in der Fenstermitte: v0.2.0 ließ sie verstreichen
        val missed = check(logged(calm.map { if (it.endMs == 102 * min) it.copy(activity = 90f) else it }))
        assertEquals(WindowCheck.Result.MISSED, missed.result); assertEquals(102 * min, missed.wouldWake); assertEquals(90, missed.strongest)
        assertEquals(WindowCheck.Result.NO_DATA, check(logged(calm.take(190))).result)
        assertEquals(WindowCheck.Result.BATTERY, check(logged(calm.take(100), 50 * min to "battery 9")).result)
        assertEquals(WindowCheck.Result.EARLY, check(logged(calm.take(200), 100 * min to "ring SMART")).result)
        assertEquals(WindowCheck.Result.OFF, WindowCheck.of(NightLog(plan.copy(windowStart = plan.deadline), calm, emptyList(), emptyList()), Sensitivity.LOW).result)
        assertEquals(WindowCheck.Result.NO_DATA, check(logged(emptyList())).result)
    }

    @Test fun `gestern erkannt heisst wie live erkannt`() {
        val n = logged(calm.map { if (it.endMs == 95 * min || it.endMs == 97 * min) it.copy(activity = 120f) else it })
        val live = detector(); val at = n.epochs.first { live.add(it) != null }.endMs
        assertEquals(at, LightSleepDetector.replay(n, Sensitivity.MEDIUM)!!.at)
    }

    @Test fun `unruhiger Schlaefer hebt die eigene Schwelle an`() {
        val d = detector()
        for (i in 1..180) d.add(e(i * .5, 50f))
        assertEquals(150f, d.threshold); assertNull(d.add(e(91.0, 100f))); assertNull(d.add(e(93.0, 100f)))
    }

    /** Ruhiger Puls bis zum Fenster, danach je Minute ein Wert. */
    private fun withPulse(s: Sensitivity = Sensitivity.MEDIUM, inWindow: (Int) -> Float) = detector(s).apply {
        for (i in 0..17) addPulse(i * 5 * min, 52f)
        for (m in 91..119) addPulse(m * min, inWindow(m))
    }

    /** Erste Weckminute ohne jede Bewegung. */
    private fun wakesAt(s: Sensitivity, inWindow: (Int) -> Float): Double? {
        val d = detector(s); for (i in 0..17) d.addPulse(i * 5 * min, 52f)
        for (i in 181..239) { if (i % 2 == 0) d.addPulse(i / 2 * min, inWindow(i / 2)); if (d.add(e(i * .5, 2f)) != null) return i * .5 }
        return null
    }

    @Test fun `eine Bewegung mit erhoehtem Puls weckt sofort`() {
        val d = detector(); for (i in 0..17) d.addPulse(i * 5 * min, 52f)
        assertFalse(d.pulseRaised(86 * min))
        d.addPulse(91 * min, 60f); d.addPulse(92 * min, 60f); d.addPulse(93 * min, 60f)
        assertTrue(d.pulseRaised(93 * min))
        assertEquals("move+pulse", d.add(e(93.5, 200f)))
        assertFalse("veralteter Puls zählt nicht", d.pulseRaised(103 * min))
    }

    @Test fun `anhaltend erhoehter Puls weckt auch ohne Bewegung`() {
        assertEquals("nach dem ersten Drittel", 100.0, wakesAt(Sensitivity.MEDIUM) { 60f }!!, 1.0)
        assertEquals("sobald drei Werte erhöht sind", 107.0, wakesAt(Sensitivity.MEDIUM) { if (it >= 105) 60f else 52f }!!, 1.0)
        assertNull("niedrig verlangt Bewegung", wakesAt(Sensitivity.LOW) { 60f })
    }

    @Test fun `normale Schwankung oder einzelne Ausreisser wecken nicht`() {
        assertNull(wakesAt(Sensitivity.HIGH) { 51f + it % 4 })
        assertNull(wakesAt(Sensitivity.HIGH) { if (it % 3 == 0) 75f else 52f })
    }

    @Test fun `Anstieg zieht das Vergleichsmittel nicht mit hoch`() {
        assertTrue(withPulse { 60f }.pulseStaysRaised(119 * min))
    }

    @Test fun `wenige Werte vor dem Fenster werden durch spaetere ergaenzt`() {
        val d = detector(); d.addPulse(70 * min, 52f); d.addPulse(80 * min, 52f)
        for (m in 91..104) d.addPulse(m * min, 52f)
        for (m in 105..107) d.addPulse(m * min, 62f)
        assertTrue(d.pulseStaysRaised(107 * min))
    }

    @Test fun `Erklaerung unterscheidet Puls und Bewegung`() {
        val pulse = (0..17).map { it * 5 * min to 52f } + (91..119).map { it * min to 62f }
        val missed = WindowCheck.of(NightLog(plan, calm, pulse, emptyList()), Sensitivity.MEDIUM)
        assertEquals(WindowCheck.Result.MISSED, missed.result); assertTrue(missed.byPulse)
        val early = listOf(100 * min to "smart pulse", 100 * min to "ring SMART")
        assertTrue(WindowCheck.of(NightLog(plan, calm.take(200), pulse, early), Sensitivity.MEDIUM).byPulse)
        assertFalse(WindowCheck.of(logged(calm.take(200), 100 * min to "smart moves=2", 100 * min to "ring SMART"), Sensitivity.MEDIUM).byPulse)
    }

    @Test fun `zu wenige Pulswerte zaehlen nicht`() {
        val d = detector(); d.addPulse(50 * min, 50f); for (m in 91..93) d.addPulse(m * min, 90f)
        assertFalse(d.pulseRaised(93 * min)); assertFalse(d.pulseStaysRaised(93 * min))
    }

    @Test fun `Schnelltest reagiert auf die erste Bewegung im Fenster`() {
        val d = LightSleepDetector(NightPlan(0, min, 3 * min, true), Sensitivity.MEDIUM)
        assertNull(d.add(Epoch(30_000, 900f))); assertNull(d.add(Epoch(70_000, 10f)))
        assertEquals("test-move", d.add(Epoch(75_000, 900f)))
    }

    @Test fun `Nachtprotokoll uebersteht Schreiben, Lesen und Abbruch`() {
        val text = listOf(
            NightLog.header(plan), NightLog.epoch(Epoch(30_000, 12.34f)), NightLog.pulse(40_000, 51.6f, 2.34f), "H,41000,50",
            NightLog.event(50_000, "smart,moves=2"), "E,60", "Unsinn", "",
        ).joinToString("\n")
        val log = NightLog.parse(text)!!
        assertEquals(plan, log.plan); assertEquals(listOf(Epoch(30_000, 12.3f)), log.epochs)
        assertEquals("mit und ohne Schwankung", listOf(40_000L to 52f, 41_000L to 50f), log.pulse); assertEquals(listOf(50_000L to "smart,moves=2"), log.events)
        assertEquals(50_000L, log.end); assertNull(NightLog.parse("E,1,2"))
    }
}
