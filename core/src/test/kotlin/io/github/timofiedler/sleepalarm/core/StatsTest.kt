package io.github.timofiedler.sleepalarm.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class StatsTest {
    private val min = Planner.MINUTE
    private val zone = ZoneId.of("Europe/Berlin")
    private fun t(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    /** Nacht ab 0 mit einem Bewegungswert je 30 s. */
    private fun night(activities: List<Float>, events: List<Pair<Long, String>> = emptyList(), pulse: List<Pair<Long, Float>> = emptyList()) =
        NightLog(NightPlan(0, 90 * min, 120 * min, false), activities.mapIndexed { i, a -> Epoch((i + 1) * 30_000L, a) }, pulse, events)

    @Test fun `Kennzahlen einer Nacht`() {
        val a = MutableList(200) { 2f }; a[50] = 90f; a[51] = 300f; a[120] = 70f
        val s = NightStats.of(night(a, listOf(100 * min to "ring SMART", 101 * min to "snooze user", 106 * min to "ring SNOOZE", 107 * min to "dismiss user", 108 * min to "mood FRESH"),
            listOf(10 * min to 60f, 20 * min to 50f)))
        assertEquals(100, s.minutes); assertEquals(99, s.calmPercent); assertEquals(2, s.moves)
        assertEquals(55, s.pulseAverage); assertEquals(50, s.pulseLowest)
        assertEquals(100 * min, s.wokenAt); assertEquals(20, s.minutesEarly); assertEquals(1, s.snoozes); assertEquals(Mood.FRESH, s.mood)
    }

    @Test fun `Bloecke fassen Gleiches zusammen und lassen Luecken`() {
        val a = MutableList(80) { 2f }; a[25] = 90f; for (i in 60..64) a[i] = 90f
        val b = NightStats.of(night(a)).blocks
        assertEquals(listOf(Rest.CALM, Rest.LIGHT, Rest.CALM, Rest.RESTLESS), b.map { it.rest })
        assertEquals(listOf(0L, 10 * min, 20 * min, 30 * min), b.map { it.start })
        val gap = NightLog(NightPlan(0, 1, 2, false), listOf(Epoch(min, 1f), Epoch(35 * min, 1f)), emptyList(), emptyList())
        assertEquals(listOf(10 * min, 40 * min), NightStats.of(gap).blocks.map { it.end })
    }

    @Test fun `kurze oder leere Nacht ist unschaedlich`() {
        val s = NightStats.of(night(emptyList()))
        assertEquals(0, s.minutes); assertNull(s.calmPercent); assertTrue(s.blocks.isEmpty()); assertNull(s.mood)
        assertNull(NightStats.of(night(List(19) { 1f })).calmPercent)
    }

    private fun stats(wake: String, minutes: Int, calm: Int?) = t(wake).let {
        NightStats(it, it - minutes * min, it, calm, 0, emptyList(), null, null, it, 0, 0, null)
    }

    @Test fun `Woche mittelt Dauer, Ruhe und Aufstehzeit`() {
        val w = WeekStats.of(listOf(stats("2026-03-10T06:40", 480, 90), stats("2026-03-09T06:20", 420, null), stats("2026-02-01T10:00", 60, 1)), t("2026-03-10T20:00"), zone)
        assertEquals(2, w.nights.size); assertEquals(450, w.averageMinutes); assertEquals(90, w.averageCalm)
        assertEquals(6 * 60 + 30, w.averageWake); assertEquals(10, w.wakeSpread)
        assertTrue(w.nights[0].deadline < w.nights[1].deadline)
    }

    @Test fun `Aufstehzeit um Mitternacht wird richtig gemittelt`() {
        val w = WeekStats.of(listOf(stats("2026-03-09T23:50", 60, 1), stats("2026-03-09T00:10", 60, 1)), t("2026-03-10T20:00"), zone)
        assertEquals(0, w.averageWake)
        val none = WeekStats.of(emptyList(), 0, zone)
        assertNull(none.averageMinutes); assertNull(none.wakeSpread)
    }
}
