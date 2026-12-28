package io.github.timofiedler.sleepalarm.core

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Bewusst nur, was der Bewegungssensor hergibt; Tief- oder Traumschlaf lassen sich damit nicht belegen. */
enum class Rest { CALM, LIGHT, RESTLESS }

/** Morgendliche Selbsteinschätzung; hilft später bei der Feinabstimmung. */
enum class Mood { TIRED, OKAY, FRESH }

data class NightBlock(val start: Long, val end: Long, val rest: Rest)

data class NightStats(
    val deadline: Long,
    val start: Long,
    val end: Long,
    /** Anteil ruhiger Zeit in Prozent; null bei zu kurzer Messung. */
    val calmPercent: Int?,
    /** Zusammenhängende Bewegungen. */
    val moves: Int,
    val blocks: List<NightBlock>,
    val pulseAverage: Int?,
    val pulseLowest: Int?,
    val wokenAt: Long?,
    /** So viele Minuten vor der spätesten Weckzeit wurde geweckt; 0 = zur Weckzeit. */
    val minutesEarly: Int,
    val snoozes: Int,
    val mood: Mood?,
) {
    val minutes: Int get() = ((end - start) / Planner.MINUTE).toInt()

    companion object {
        private const val MOVE = 60f
        private const val STRONG = 200f
        private const val BLOCK = 10 * Planner.MINUTE

        fun of(n: NightLog): NightStats {
            val ring = n.events.firstOrNull { it.second.startsWith("ring ") }?.first
            val start = n.plan.trackStart
            val end = maxOf(start, ring ?: n.epochs.lastOrNull()?.endMs ?: start)
            val epochs = n.epochs.filter { it.endMs <= end + Planner.MINUTE / 2 }
            var moves = 0
            epochs.forEachIndexed { i, e -> if (e.activity >= MOVE && (i == 0 || epochs[i - 1].activity < MOVE)) moves++ }
            return NightStats(
                deadline = n.plan.deadline, start = start, end = end,
                calmPercent = if (epochs.size < 20) null else (100f * epochs.count { it.activity < MOVE } / epochs.size).roundToInt(),
                moves = moves,
                blocks = blocks(epochs, start),
                pulseAverage = n.pulse.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.roundToInt(),
                pulseLowest = n.pulse.minOfOrNull { it.second }?.roundToInt(),
                wokenAt = ring,
                minutesEarly = ring?.let { ((n.plan.deadline - it) / Planner.MINUTE).toInt().coerceAtLeast(0) } ?: 0,
                snoozes = n.events.count { it.second.startsWith("snooze ") },
                mood = n.events.lastOrNull { it.second.startsWith("mood ") }?.second?.removePrefix("mood ")
                    ?.let { m -> Mood.entries.firstOrNull { it.name == m } },
            )
        }

        /** 10-Minuten-Blöcke; gleiche Nachbarn werden zusammengefasst, Messlücken bleiben Lücken. */
        private fun blocks(epochs: List<Epoch>, start: Long): List<NightBlock> {
            val out = mutableListOf<NightBlock>()
            epochs.groupBy { (it.endMs - 1 - start) / BLOCK }.toSortedMap().forEach { (i, es) ->
                val rest = when {
                    es.count { it.activity >= MOVE } >= 4 || es.count { it.activity >= STRONG } >= 2 -> Rest.RESTLESS
                    es.any { it.activity >= MOVE } -> Rest.LIGHT
                    else -> Rest.CALM
                }
                val from = start + i * BLOCK
                val last = out.lastOrNull()
                if (last != null && last.end == from && last.rest == rest) out[out.lastIndex] = last.copy(end = from + BLOCK)
                else out += NightBlock(from, from + BLOCK, rest)
            }
            return out
        }
    }
}

data class WeekStats(
    val nights: List<NightStats>,
    val averageMinutes: Int?,
    val averageCalm: Int?,
    /** Mittlere Aufstehzeit in Minuten seit Mitternacht. */
    val averageWake: Int?,
    /** Mittlere Abweichung der Aufstehzeit in Minuten; klein = regelmäßig. */
    val wakeSpread: Int?,
) {
    companion object {
        const val DAY = 24 * 60

        /** Echte Nächte der letzten sieben Tage, älteste zuerst. */
        fun of(all: List<NightStats>, now: Long, zone: ZoneId): WeekStats {
            val week = all.filter { it.deadline > now - 7 * DAY * Planner.MINUTE && it.minutes > 0 }.sortedBy { it.deadline }
            val wakes = week.mapNotNull { it.wokenAt }.map { Instant.ofEpochMilli(it).atZone(zone).run { hour * 60 + minute } }
            // Auf den ersten Wert beziehen, damit 23:50 und 00:10 nah beieinanderliegen.
            val offsets = wakes.map { Math.floorMod(it - wakes[0] + DAY / 2, DAY) - DAY / 2 }
            val mean = offsets.takeIf { it.isNotEmpty() }?.average()
            return WeekStats(
                week,
                averageMinutes = week.takeIf { it.isNotEmpty() }?.map { it.minutes }?.average()?.roundToInt(),
                averageCalm = week.mapNotNull { it.calmPercent }.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
                averageWake = mean?.let { Math.floorMod(wakes[0] + it.roundToInt(), DAY) },
                wakeSpread = mean?.takeIf { offsets.size >= 2 }?.let { m -> offsets.map { abs(it - m) }.average().roundToInt() },
            )
        }
    }
}
