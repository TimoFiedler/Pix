package io.github.timofiedler.sleepalarm.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PatternAndInsightTest {
    @Test fun `alle Muster sind gueltig, steigern sich und unterscheiden sich`() {
        for (style in VibrationStyle.entries) {
            val low = VibrationPattern.of(style, 0f); val high = VibrationPattern.of(style, 5f)
            for (p in listOf(low, high)) {
                assertEquals("$style", p.timings.size, p.amplitudes.size)
                assertTrue(p.amplitudes.all { it in 0..255 }); assertTrue(p.duration in 500..6000)
                assertEquals("Pause am Ende, sonst brummt es durch", 0, p.amplitudes.last())
                assertTrue("spürbar", p.amplitudes.max() >= 90)
            }
            assertTrue("$style", high.amplitudes.max() > low.amplitudes.max())
            assertEquals(2 * low.duration, low.times(2).duration)
            assertEquals(24, low.shape(24).size); assertTrue(low.shape(24).any { it > 0 })
        }
        assertEquals(VibrationStyle.entries.size, VibrationStyle.entries.map { VibrationPattern.of(it, 1f).shape(40) }.toSet().size)
    }

    private val zone = ZoneId.of("Europe/Berlin")
    private val now = LocalDateTime.parse("2026-03-15T20:00").atZone(zone).toInstant().toEpochMilli() // Sonntag

    /** Nacht, die vor [daysAgo] Tagen um [wake] endete. */
    private fun n(daysAgo: Int, minutes: Int, mood: Mood? = null, wake: String = "06:30", calm: Int = 90, snoozes: Int = 0): NightStats {
        val at = LocalDateTime.parse("2026-03-15T$wake").minusDays(daysAgo.toLong()).atZone(zone).toInstant().toEpochMilli()
        return NightStats(at, at - minutes * 60_000L, at, minutes, calm, 0, emptyList(), null, null, at, 0, snoozes, mood)
    }

    @Test fun `Erkenntnisse aus genug Daten`() {
        val nights = listOf(n(0, 540, Mood.FRESH, "08:30"), n(1, 500, Mood.FRESH, "08:30"), n(2, 400, Mood.TIRED), n(3, 380, Mood.TIRED, snoozes = 4),
            n(8, 480, calm = 80), n(9, 480, calm = 80), n(10, 480, calm = 80))
        assertEquals(listOf(Insight.Goal(2, 4), Insight.MoodSleep(130), Insight.Weekend(80), Insight.Trend(10), Insight.Snoozing(10)), Insight.of(nights, 480, now, zone))
    }

    @Test fun `erst gegen Morgen gemessene Naechte sagen nichts zur Schlafdauer`() {
        val short = List(4) { n(it, 120, if (it < 2) Mood.FRESH else Mood.TIRED).copy(wholeNight = false) }
        assertTrue(Insight.of(short, 480, now, zone).none { it is Insight.Goal || it is Insight.MoodSleep })
        val plan = NightPlan(0, 90 * 60_000L, 120 * 60_000L, false); val e = (1..240).map { Epoch(it * 30_000L, 1f) }
        assertFalse(NightStats.of(NightLog(plan, e, emptyList(), emptyList())).wholeNight)
        assertTrue(NightStats.of(NightLog(plan.copy(windowStart = 100 * 60_000L), e, emptyList(), emptyList())).wholeNight)
    }

    @Test fun `ohne genug Daten keine Behauptung`() {
        assertTrue(Insight.of(listOf(n(0, 480, Mood.FRESH), n(1, 300, Mood.TIRED)), 480, now, zone).isEmpty())
        assertTrue("Kurzmessungen zählen nicht", Insight.of(List(5) { n(it, 30) }, 480, now, zone).isEmpty())
        assertTrue(Insight.of(emptyList(), 480, now, zone).isEmpty())
    }
}
