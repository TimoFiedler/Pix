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
        val far = detector()
        assertNull(far.add(e(91.0, 200f))); assertNull(far.add(e(102.0, 200f)))
    }

    @Test fun `im letzten Drittel genuegt eine Bewegung`() {
        assertNull(detector().add(e(109.0, 200f)))
        assertEquals("late-move", detector().add(e(110.0, 200f)))
    }

    @Test fun `Empfindlichkeit aendert die Schwelle`() {
        assertNull(detector(Sensitivity.LOW).add(e(115.0, 100f)))
        assertNotNull(detector(Sensitivity.MEDIUM).add(e(115.0, 100f)))
        assertNull(detector(Sensitivity.MEDIUM).add(e(115.0, 40f)))
        assertNotNull(detector(Sensitivity.HIGH).add(e(115.0, 40f)))
    }

    @Test fun `unruhiger Schlaefer hebt die eigene Schwelle an`() {
        val d = detector()
        for (i in 1..180) d.add(e(i * .5, 50f))
        assertEquals(150f, d.threshold); assertNull(d.add(e(115.0, 100f)))
    }

    @Test fun `erhoehter Puls ersetzt die zweite Bewegung, weckt aber nie allein`() {
        val d = detector()
        for (i in 0..8) d.addPulse(i * 10 * min, 52f)
        assertFalse(d.pulseRaised(81 * min))
        d.addPulse(91 * min, 60f)
        assertTrue(d.pulseRaised(92 * min))
        assertNull(d.add(e(92.0, 2f)))
        assertEquals("move+pulse", d.add(e(92.5, 200f)))
        assertFalse("veralteter Puls zählt nicht", d.pulseRaised(100 * min))
    }

    @Test fun `zu wenige Pulswerte zaehlen nicht`() {
        val d = detector(); d.addPulse(89 * min, 50f); d.addPulse(91 * min, 90f)
        assertFalse(d.pulseRaised(91 * min))
    }

    @Test fun `Schnelltest reagiert auf die erste Bewegung im Fenster`() {
        val d = LightSleepDetector(NightPlan(0, min, 3 * min, true), Sensitivity.MEDIUM)
        assertNull(d.add(Epoch(30_000, 900f))); assertNull(d.add(Epoch(70_000, 10f)))
        assertEquals("test-move", d.add(Epoch(75_000, 900f)))
    }

    @Test fun `Nachtprotokoll uebersteht Schreiben, Lesen und Abbruch`() {
        val text = listOf(
            NightLog.header(plan), NightLog.epoch(Epoch(30_000, 12.34f)), NightLog.pulse(40_000, 51.6f),
            NightLog.event(50_000, "smart,moves=2"), "E,60", "Unsinn", "",
        ).joinToString("\n")
        val log = NightLog.parse(text)!!
        assertEquals(plan, log.plan); assertEquals(listOf(Epoch(30_000, 12.3f)), log.epochs)
        assertEquals(listOf(40_000L to 52f), log.pulse); assertEquals(listOf(50_000L to "smart,moves=2"), log.events)
        assertEquals(50_000L, log.end); assertNull(NightLog.parse("E,1,2"))
    }
}
