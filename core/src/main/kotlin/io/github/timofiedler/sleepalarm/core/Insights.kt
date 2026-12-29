package io.github.timofiedler.sleepalarm.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Beobachtung aus den eigenen Nächten. Nur einfache Vergleiche von Mittelwerten, keine Diagnose. */
sealed interface Insight {
    /** An fitten Morgen [minutes] länger (negativ: kürzer) geschlafen als an müden. */
    data class MoodSleep(val minutes: Int) : Insight
    /** Ziel erreicht in [hit] von [of] Nächten der letzten 7 Tage. */
    data class Goal(val hit: Int, val of: Int) : Insight
    /** Am Wochenende [minutes] später (negativ: früher) geweckt als unter der Woche. */
    data class Weekend(val minutes: Int) : Insight
    /** Ruhige Zeit gegenüber der Vorwoche in Prozentpunkten. */
    data class Trend(val points: Int) : Insight
    /** Mittlere Zahl Schlummern pro Nacht, falls es oft vorkommt. */
    data class Snoozing(val tenths: Int) : Insight

    companion object {
        private const val DAY = 24 * 60 * Planner.MINUTE

        fun of(all: List<NightStats>, goalMinutes: Int, now: Long, zone: ZoneId): List<Insight> {
            val nights = all.filter { it.minutes >= 60 && it.deadline > now - 60 * DAY }
            fun List<NightStats>.avg(f: (NightStats) -> Int) = map(f).average()
            val week = nights.filter { it.deadline > now - 7 * DAY }
            val before = nights.filter { it.deadline <= now - 7 * DAY && it.deadline > now - 14 * DAY }
            return buildList {
                // Zur Schlafdauer nur Nächte, die ab dem Abend gemessen wurden
                val whole = nights.filter { it.wholeNight }
                val wholeWeek = week.filter { it.wholeNight }
                if (wholeWeek.size >= 3) add(Goal(wholeWeek.count { it.minutes >= goalMinutes }, wholeWeek.size))
                val fresh = whole.filter { it.mood == Mood.FRESH }; val tired = whole.filter { it.mood == Mood.TIRED }
                if (fresh.size >= 2 && tired.size >= 2) {
                    val d = (fresh.avg { it.minutes } - tired.avg { it.minutes }).roundToInt()
                    if (abs(d) >= 15) add(MoodSleep(d))
                }
                val wakes = nights.mapNotNull { n -> n.wokenAt?.let { Instant.ofEpochMilli(it).atZone(zone) } }
                    .groupBy({ it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY }, { it.hour * 60 + it.minute })
                val we = wakes[true].orEmpty(); val wd = wakes[false].orEmpty()
                if (we.size >= 2 && wd.size >= 2) (we.average() - wd.average()).roundToInt().let { if (abs(it) >= 30) add(Weekend(it)) }
                val c1 = week.mapNotNull { it.calmPercent }; val c0 = before.mapNotNull { it.calmPercent }
                if (c1.size >= 3 && c0.size >= 3) (c1.average() - c0.average()).roundToInt().let { if (abs(it) >= 3) add(Trend(it)) }
                if (week.size >= 3) (week.avg { it.snoozes } * 10).roundToInt().let { if (it >= 10) add(Snoozing(it)) }
            }
        }
    }
}
