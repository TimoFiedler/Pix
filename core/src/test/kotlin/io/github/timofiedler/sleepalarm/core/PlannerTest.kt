package io.github.timofiedler.sleepalarm.core

import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class PlannerTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val cfg = AlarmConfig(enabled = true, hour = 6, minute = 30, windowMinutes = 30)
    private fun t(s: String, z: ZoneId = berlin) = LocalDateTime.parse(s).atZone(z).toInstant().toEpochMilli()
    private fun plan(c: AlarmConfig, s: AlarmState, now: String) = Planner.plan(c, s, t(now), berlin)

    @Test fun `naechste Klingelzeit heute oder morgen`() {
        assertEquals(t("2026-03-10T06:30"), Planner.nextDeadline(cfg, t("2026-03-10T05:00"), berlin))
        assertEquals(t("2026-03-11T06:30"), Planner.nextDeadline(cfg, t("2026-03-10T06:30"), berlin))
    }

    @Test fun `nur gewaehlte Wochentage`() {
        val mo = cfg.copy(days = 1)
        assertEquals(t("2026-03-16T06:30"), Planner.nextDeadline(mo, t("2026-03-09T06:30"), berlin))
        assertEquals(t("2026-03-16T06:30"), Planner.nextDeadline(cfg.copy(days = AlarmConfig.WORKDAYS), t("2026-03-13T07:00"), berlin))
    }

    @Test fun `ausgeschaltet stellt nichts`() {
        assertEquals(Schedule(), plan(cfg.copy(enabled = false), AlarmState(), "2026-03-10T05:00"))
    }

    @Test fun `Sommerzeit - fehlende Stunde klingelt trotzdem`() {
        val c = cfg.copy(hour = 2, minute = 30)
        assertEquals(t("2026-03-29T03:30"), Planner.nextDeadline(c, t("2026-03-28T22:00"), berlin))
        // Ortszeit bleibt über die Umstellung gleich
        assertEquals(t("2026-03-29T06:30"), Planner.nextDeadline(cfg, t("2026-03-28T22:00"), berlin))
        assertEquals(t("2026-10-25T06:30"), Planner.nextDeadline(cfg, t("2026-10-24T22:00"), berlin))
    }

    @Test fun `Winterzeit - doppelte Stunde klingelt nur einmal`() {
        val c = cfg.copy(hour = 2, minute = 30)
        val first = Planner.nextDeadline(c, t("2026-10-24T22:00"), berlin)!!
        assertEquals(t("2026-10-26T02:30"), Planner.nextDeadline(c, first, berlin))
    }

    @Test fun `Zeitzonenwechsel folgt der Ortszeit`() {
        val ny = ZoneId.of("America/New_York")
        val now = t("2026-03-10T20:00")
        assertEquals(t("2026-03-11T06:30", ny), Planner.plan(cfg, AlarmState(), now, ny).deadline)
    }

    @Test fun `verpasst innerhalb einer Stunde wird nachgeholt, danach nicht`() {
        val s = plan(cfg, AlarmState(), "2026-03-10T07:15")
        assertEquals(RingReason.MISSED, s.ringNow)
        assertEquals(t("2026-03-10T06:30"), s.ringDeadline)
        val late = plan(cfg, AlarmState(), "2026-03-10T07:31")
        assertNull(late.ringNow)
        assertEquals(t("2026-03-11T06:30"), late.deadline)
    }

    @Test fun `Einschalten nach der Weckzeit klingelt nicht sofort`() {
        val now = t("2026-03-10T06:45")
        val st = Planner.edited(cfg.copy(enabled = false), cfg, AlarmState(), now, berlin)
        val s = Planner.plan(cfg, st, now, berlin)
        assertNull(s.ringNow)
        assertEquals(t("2026-03-11T06:30"), s.deadline)
    }

    @Test fun `Uhr steht nach leerem Akku auf 1970`() {
        val st = AlarmState(handledUntil = t("2026-03-09T06:30"))
        assertEquals(t("2026-03-10T06:30"), Planner.plan(cfg, st, 0, berlin).deadline)
        assertEquals(RingReason.MISSED, plan(cfg, st, "2026-03-10T06:40").ringNow)
    }

    @Test fun `frueh geweckt - Deadline bleibt scharf bis ausgeschaltet`() {
        val now = t("2026-03-10T06:10"); val dl = t("2026-03-10T06:30")
        val ringing = Planner.ringing(AlarmState(), dl, false, now)
        assertEquals(dl, Planner.plan(cfg, ringing, now, berlin).deadline)
        val snoozed = Planner.snoozed(ringing, now, 5 * Planner.MINUTE)
        val s = Planner.plan(cfg, snoozed, now, berlin)
        assertEquals(dl, s.deadline); assertEquals(now + 5 * Planner.MINUTE, s.snooze)
        val (c2, off) = Planner.dismissed(cfg, ringing, now)
        val after = Planner.plan(c2, off, now, berlin)
        assertNull(after.ringNow); assertEquals(t("2026-03-11T06:30"), after.deadline)
    }

    @Test fun `Schlummern nach der Deadline klingelt erneut`() {
        val dl = t("2026-03-10T06:30")
        val st = Planner.snoozed(Planner.ringing(AlarmState(), dl, false, dl), dl, 5 * Planner.MINUTE)
        assertNull(plan(cfg, st, "2026-03-10T06:33").ringNow)
        assertEquals(RingReason.SNOOZE, plan(cfg, st, "2026-03-10T06:35").ringNow)
        // Neustart danach: Schlummern geht eine Stunde lang nicht verloren
        assertEquals(RingReason.SNOOZE, plan(cfg, st, "2026-03-10T07:35").ringNow)
        assertFalse(Planner.expired(st, t("2026-03-10T07:35")))
        // Uhr war aus und kommt erst abends ans Ladegerät: nicht mehr klingeln
        assertTrue(Planner.expired(st, t("2026-03-10T20:00")))
        assertTrue(Planner.expired(Planner.ringing(AlarmState(), dl, false, dl), t("2026-03-10T20:00")))
        assertFalse(Planner.expired(AlarmState(), t("2026-03-10T20:00")))
    }

    @Test fun `Schlummern vor der Deadline endet spaetestens an der Deadline`() {
        val dl = t("2026-03-10T06:30")
        val early = Planner.snoozed(Planner.ringing(AlarmState(), dl, false, t("2026-03-10T06:20")), t("2026-03-10T06:28"), 5 * Planner.MINUTE)
        assertNull(plan(cfg, early, "2026-03-10T06:29").ringNow)
        assertEquals(RingReason.DEADLINE, plan(cfg, early, "2026-03-10T06:30").ringNow)
        // Früh geklingelt, erst nach der Deadline geschlummert: volle Schlummerzeit
        val late = Planner.snoozed(Planner.ringing(AlarmState(), dl, false, t("2026-03-10T06:20")), t("2026-03-10T06:31"), 5 * Planner.MINUTE)
        assertNull(plan(cfg, late, "2026-03-10T06:32").ringNow)
    }

    @Test fun `Kontrollwecker folgt auf jeden Klingelzeitpunkt`() {
        val dl = t("2026-03-10T06:30")
        assertEquals(dl + 60_000, plan(cfg, AlarmState(), "2026-03-10T01:00").watchdog)
        assertEquals(dl + 120_000, Planner.plan(cfg, Planner.ringing(AlarmState(), dl, false, dl), dl + 60_000, berlin).watchdog)
        assertNull(plan(cfg.copy(enabled = false), AlarmState(), "2026-03-10T01:00").watchdog)
    }

    @Test fun `Prozessabbruch beim Klingeln setzt fort`() {
        val dl = t("2026-03-10T06:30")
        val s = plan(cfg, Planner.ringing(AlarmState(), dl, false, dl), "2026-03-10T06:32")
        assertEquals(RingReason.RESUMED, s.ringNow); assertEquals(dl, s.ringDeadline)
    }

    @Test fun `einmaliger Wecker schaltet sich nach dem Klingeln ab`() {
        val once = cfg.copy(days = 0); val dl = t("2026-03-10T06:30")
        val (c, s) = Planner.dismissed(once, Planner.ringing(AlarmState(), dl, false, dl), dl + 1000)
        assertFalse(c.enabled); assertEquals(Schedule(), Planner.plan(c, s, dl + 1000, berlin))
    }

    @Test fun `Abschalten waehrend des Klingelns beendet es, Test laeuft weiter`() {
        val r = Planner.ringing(AlarmState(), 5, false, 5)
        assertEquals(Phase.IDLE, Planner.edited(cfg, cfg.copy(enabled = false), r, 6, berlin).phase)
        assertEquals(Phase.RINGING, Planner.edited(cfg, cfg.copy(enabled = false), r.copy(activeIsTest = true), 6, berlin).phase)
        assertEquals(Phase.RINGING, Planner.edited(cfg, cfg.copy(minute = 31), r, 6, berlin).phase)
    }

    @Test fun `Messung startet automatisch vor dem Fenster`() {
        val evening = plan(cfg, AlarmState(), "2026-03-09T22:00")
        assertNull(evening.track); assertEquals(t("2026-03-10T04:30"), evening.trackStart)
        val night = plan(cfg, AlarmState(), "2026-03-10T04:30")
        assertEquals(t("2026-03-10T06:00"), night.track!!.windowStart)
        assertEquals("Kontrolle nach 15 min", t("2026-03-10T04:45"), night.trackStart)
        assertEquals("Umschalten zum Fensterbeginn", t("2026-03-10T06:00"), plan(cfg, AlarmState(), "2026-03-10T05:50").trackStart)
        assertEquals("im Fenster alle 3 min", t("2026-03-10T06:13"), plan(cfg, AlarmState(), "2026-03-10T06:10").trackStart)
        assertNull("nicht über die Weckzeit hinaus", plan(cfg, AlarmState(), "2026-03-10T06:28").trackStart)
    }

    @Test fun `Nacht starten misst sofort, ohne Fenster nur dann`() {
        val dl = t("2026-03-10T06:30")
        assertNotNull(plan(cfg, AlarmState(nightForDeadline = dl), "2026-03-09T22:00").track)
        val noWindow = cfg.copy(windowMinutes = 0)
        assertNull(plan(noWindow, AlarmState(), "2026-03-10T05:00").track)
        assertNotNull(plan(noWindow, AlarmState(nightForDeadline = dl), "2026-03-10T05:00").track)
    }

    @Test fun `Schlafenszeit folgt aus dem Schlafziel`() {
        val c = cfg.copy(goalMinutes = 450)
        assertEquals(t("2026-03-09T23:00"), plan(c, AlarmState(), "2026-03-09T20:00").bedtime)
        assertNull("nur auf Wunsch", plan(c, AlarmState(), "2026-03-09T20:00").reminder)
        val on = c.copy(bedtimeReminder = true)
        assertEquals(t("2026-03-09T23:00"), plan(on, AlarmState(), "2026-03-09T20:00").reminder)
        assertNull("vorbei", plan(on, AlarmState(), "2026-03-09T23:00").reminder)
        assertNull("schläft schon", plan(on, AlarmState(nightForDeadline = t("2026-03-10T06:30")), "2026-03-09T20:00").reminder)
        assertNull(plan(on.copy(enabled = false), AlarmState(), "2026-03-09T20:00").reminder)
    }

    @Test fun `Gute Nacht nur vor einer nahen Weckzeit`() {
        val c = cfg.copy(days = AlarmConfig.WORKDAYS)
        fun possible(at: String) = Planner.nightPossible(plan(c, AlarmState(), at), t(at))
        assertTrue("Donnerstagabend", possible("2026-03-12T22:00"))
        assertFalse("Freitagabend, Wecker erst Montag", possible("2026-03-13T22:00"))
        assertTrue("Sonntagabend", possible("2026-03-15T22:00"))
        assertFalse(Planner.nightPossible(Schedule(), 0))
    }

    @Test fun `eigene Weckzeit je Wochentag`() {
        val c = cfg.withDayTime(DayOfWeek.SATURDAY, 9 * 60).withDayTime(DayOfWeek.MONDAY, 5 * 60 + 15)
        assertEquals("Freitag normal", t("2026-03-13T06:30"), Planner.nextDeadline(c, t("2026-03-12T20:00"), berlin))
        assertEquals(t("2026-03-14T09:00"), Planner.nextDeadline(c, t("2026-03-13T20:00"), berlin))
        assertEquals("Samstag 7 Uhr: noch heute um 9", t("2026-03-14T09:00"), Planner.nextDeadline(c, t("2026-03-14T07:00"), berlin))
        assertEquals(t("2026-03-16T05:15"), Planner.nextDeadline(c, t("2026-03-15T20:00"), berlin))
        // Zeit ändern trifft den Tag mit eigener Zeit, sonst die allgemeine
        assertEquals(10 * 60, c.withTime(DayOfWeek.SATURDAY, 10, 0).minuteOn(DayOfWeek.SATURDAY)); assertEquals(6, c.withTime(DayOfWeek.SATURDAY, 10, 0).hour)
        assertEquals(7, c.withTime(DayOfWeek.FRIDAY, 7, 0).hour); assertEquals(9 * 60, c.withTime(DayOfWeek.FRIDAY, 7, 0).minuteOn(DayOfWeek.SATURDAY))
        assertEquals(cfg, c.withDayTime(DayOfWeek.SATURDAY, null).withDayTime(DayOfWeek.MONDAY, null))
        assertEquals("einmalig gilt die allgemeine Zeit", 6 * 60 + 30, c.copy(days = 0).minuteOn(DayOfWeek.SATURDAY))
        assertFalse(cfg.sameTiming(c))
    }

    @Test fun `naechsten Wecker ueberspringen`() {
        val c = cfg.copy(skipAt = t("2026-03-10T06:30"))
        assertEquals(t("2026-03-11T06:30"), plan(c, AlarmState(), "2026-03-09T22:00").deadline)
        assertNull("wird auch nicht als verpasst nachgeholt", plan(c, AlarmState(), "2026-03-10T06:40").ringNow)
        assertEquals("nur an einem Tag in der Woche: eine Woche weiter", t("2026-03-16T06:30"),
            plan(cfg.copy(days = 1, skipAt = t("2026-03-09T06:30")), AlarmState(), "2026-03-08T22:00").deadline)
    }

    @Test fun `Ueberspringen unterdrueckt nichts anderes`() {
        // Freitagabend Montag übersprungen, dann Sonntag dazugenommen: Sonntag klingelt
        val fri = cfg.copy(days = AlarmConfig.WORKDAYS, skipAt = t("2026-03-16T06:30"))
        assertEquals(t("2026-03-17T06:30"), plan(fri, AlarmState(), "2026-03-13T22:00").deadline)
        assertEquals(t("2026-03-15T06:30"), plan(fri.toggled(DayOfWeek.SUNDAY), AlarmState(), "2026-03-13T22:00").deadline)
        // Morgen übersprungen, dann neue Zeit für morgen: klingelt
        val c = cfg.copy(skipAt = t("2026-03-10T06:30"))
        assertEquals(t("2026-03-10T06:00"), plan(c.withTime(null, 6, 0), AlarmState(), "2026-03-09T22:00").deadline)
        // Aus- und wieder eingeschaltet: klingelt
        val off = c.copy(enabled = false).changedFrom(c); val on = off.copy(enabled = true).changedFrom(off)
        assertEquals(0L, on.skipAt); assertEquals(c, c.changedFrom(c))
    }

    @Test fun `Aenderung an anderen Tagen laesst heute und die laufende Nacht in Ruhe`() {
        val dl = t("2026-03-10T06:30"); val saturday = cfg.withDayTime(DayOfWeek.SATURDAY, 540)
        // Früh geweckt und ausgeschaltet, dann Samstag geändert: 06:30 klingelt nicht noch einmal
        val now = t("2026-03-10T06:15")
        val kept = Planner.edited(cfg, saturday, AlarmState(handledUntil = dl), now, berlin)
        assertEquals(dl, kept.handledUntil); assertEquals(t("2026-03-11T06:30"), Planner.plan(saturday, kept, now, berlin).deadline)
        // Heutige Zeit selbst geändert: gilt
        val later = cfg.copy(minute = 45)
        assertEquals(t("2026-03-10T06:45"), Planner.plan(later, Planner.edited(cfg, later, AlarmState(handledUntil = dl), now, berlin), now, berlin).deadline)
        // Laufende Messung bleibt, solange ihre Weckzeit gilt
        val evening = t("2026-03-09T22:35"); val night = AlarmState(nightForDeadline = dl)
        assertEquals(dl, Planner.edited(cfg, saturday, night, evening, berlin).nightForDeadline)
        assertEquals(0L, Planner.edited(cfg, later, night, evening, berlin).nightForDeadline)
    }

    @Test fun `ausgeschalteter Wecker kennt den Tag, der zuerst dran waere`() {
        val c = cfg.withDayTime(DayOfWeek.SATURDAY, 540).copy(enabled = false)
        val day = Planner.nextDay(c, t("2026-03-13T20:00"), berlin); assertEquals(DayOfWeek.SATURDAY, day)
        assertEquals("07:00 gewählt heißt 07:00", t("2026-03-14T07:00"), Planner.nextDeadline(c.withTime(day, 7, 0), t("2026-03-13T20:00"), berlin))
    }

    @Test fun `abgeloestes Nickerchen klingelt nach dem Wecker nicht wieder`() {
        val dl = t("2026-03-10T06:30"); val nap = TestPlan(dl - 1_000_000, dl - 120_000, dl - 120_000, nap = true)
        val (c, s) = Planner.dismissed(cfg, Planner.ringing(AlarmState(test = nap), dl, false, dl), dl + 5_000)
        assertNull(s.test); assertNull(Planner.plan(c, s, dl + 5_000, berlin).ringNow)
        val future = nap.copy(deadline = dl + 600_000)
        assertEquals("ein noch laufendes bleibt", future, Planner.dismissed(cfg, Planner.ringing(AlarmState(test = future), dl, false, dl), dl + 5_000).second.test)
    }

    @Test fun `Nickerchen klingelt neben dem echten Wecker und laesst die Messung laufen`() {
        val now = t("2026-03-10T05:00")
        val st = AlarmState(test = TestPlan(now, now + 1_200_000, now + 1_200_000, nap = true))
        val s = Planner.plan(cfg, st, now, berlin)
        assertEquals(now + 1_200_000, s.testDeadline); assertEquals(t("2026-03-10T06:30"), s.deadline)
        assertFalse("misst die echte Nacht", s.track!!.isTest)
        assertEquals(RingReason.NAP, Planner.plan(cfg, st, now + 1_200_000, berlin).ringNow)
        assertEquals("klappt auch ohne Wecker", RingReason.NAP, Planner.plan(cfg.copy(enabled = false), st, now + 1_200_000, berlin).ringNow)
    }

    @Test fun `Einstellung von v0_1_0 bleibt lesbar`() {
        val old = AlarmConfig.decode("enabled=true;hour=7;minute=5;days=31;window=20;sensitivity=LOW;sound=false;heartRate=true;updatedAt=7")
        assertEquals(AlarmConfig(true, 7, 5, 31, 20, Sensitivity.LOW, false, true, updatedAt = 7), old)
        assertEquals(480, AlarmConfig.decode("goal=9999").goalMinutes)
        assertEquals(mapOf(1 to 60), AlarmConfig.decode("dayTimes=1:60|9:5|2:|x:3|3:1440|").dayTimes)
        assertEquals(AlarmTone.CLASSIC, AlarmConfig.decode("tone=NEU;volume=500;snooze=0").tone)
    }

    @Test fun `Schnelltest laesst den echten Wecker unberuehrt`() {
        val now = t("2026-03-09T22:00")
        val st = AlarmState(test = TestPlan(now, now + 60_000, now + 180_000))
        val s = Planner.plan(cfg, st, now, berlin)
        assertEquals(t("2026-03-10T06:30"), s.deadline); assertEquals(now + 180_000, s.testDeadline)
        assertTrue(s.track!!.isTest)
        assertEquals(RingReason.DEADLINE, plan(cfg, AlarmState(), "2026-03-10T06:30").ringNow)
        val due = Planner.plan(cfg, st, now + 180_000, berlin)
        assertEquals(RingReason.TEST, due.ringNow)
        val (c, off) = Planner.dismissed(cfg, Planner.ringing(st, now + 180_000, true, now + 180_000), now + 181_000)
        assertNull(off.test); assertEquals(st.handledUntil, off.handledUntil); assertTrue(c.enabled)
    }

    @Test fun `Einstellung uebersteht Speichern und Muell`() {
        val c = AlarmConfig(true, 23, 59, 5, 45, Sensitivity.HIGH, false, true, VibrationStyle.HEARTBEAT, 435, true, AlarmTone.BIRDS, 60, 90, 10, mapOf(5 to 540, 0 to 0), 77, 99)
        assertEquals(c, AlarmConfig.decode(c.encode()))
        assertEquals(AlarmConfig(), AlarmConfig.decode(null))
        assertEquals(AlarmConfig(), AlarmConfig.decode("hour=99;minute=x;days=-1;foo;=;neu=1"))
        assertTrue(cfg.copy(days = 0).toggled(DayOfWeek.SUNDAY).ringsOn(DayOfWeek.SUNDAY))
    }
}

class SyncTest {
    @Test fun `neuere Einstellung gewinnt, auch bei falsch gehender Uhr`() {
        val watch = AlarmConfig(updatedAt = 1000)
        assertFalse(Sync.accepts(watch, AlarmConfig(updatedAt = 1000)))
        assertTrue(Sync.accepts(watch, AlarmConfig(updatedAt = Sync.stamp(watch, 10))))
    }
}
