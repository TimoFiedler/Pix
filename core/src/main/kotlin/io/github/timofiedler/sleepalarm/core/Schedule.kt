package io.github.timofiedler.sleepalarm.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

enum class Phase { IDLE, RINGING, SNOOZED }

enum class RingReason { DEADLINE, MISSED, SMART, SNOOZE, RESUMED, TEST, NAP }

/**
 * Zusätzliches Klingeln neben dem echten Wecker: der Schnelltest (eine Nacht im Zeitraffer)
 * oder mit [nap] ein Nickerchen, das ohne Messung zur festen Zeit weckt.
 */
data class TestPlan(val startedAt: Long, val windowStart: Long, val deadline: Long, val nap: Boolean = false)

/** Alles, was einen Neustart überleben muss. */
data class AlarmState(
    /** Klingelzeiten bis einschließlich hier sind erledigt. */
    val handledUntil: Long = 0,
    val phase: Phase = Phase.IDLE,
    /** Klingelzeit, zu der das laufende Klingeln/Schlummern gehört. */
    val activeDeadline: Long = 0,
    val activeIsTest: Boolean = false,
    /** Beginn des Klingelns, beim Schlummern der Zeitpunkt des Schlummerns. */
    val ringStartedAt: Long = 0,
    val snoozeUntil: Long = 0,
    /** "Nacht starten" wurde für diese Klingelzeit gedrückt. */
    val nightForDeadline: Long = 0,
    val test: TestPlan? = null,
)

/** Eine Nacht aus Sicht der Messung. */
data class NightPlan(val trackStart: Long, val windowStart: Long, val deadline: Long, val isTest: Boolean)

/** Ergebnis der Planung: welche Systemwecker gestellt sein müssen und was sofort zu tun ist. */
data class Schedule(
    val deadline: Long? = null,
    val testDeadline: Long? = null,
    val snooze: Long? = null,
    /** Kontrollwecker: prüft kurz nach jedem Klingelzeitpunkt, ob wirklich geklingelt wird. */
    val watchdog: Long? = null,
    /** Nächster Zeitpunkt für die Messung: Beginn, Fensteranfang oder Kontrolle, ob sie noch läuft. */
    val trackStart: Long? = null,
    /** Empfohlene Schlafenszeit zur nächsten Klingelzeit; kann in der Vergangenheit liegen. */
    val bedtime: Long? = null,
    /** Erinnerung an die Schlafenszeit, falls gewünscht und noch nicht vorbei. */
    val reminder: Long? = null,
    val ringNow: RingReason? = null,
    /** Deadline, zu der [ringNow] gehört. */
    val ringDeadline: Long = 0,
    val ringIsTest: Boolean = false,
    /** Nacht, die jetzt gemessen werden soll. */
    val track: NightPlan? = null,
)

/**
 * Reine Funktionen ohne Android-Abhängigkeit. Die Klingelzeit wird immer frisch aus der
 * Einstellung berechnet, daher überleben Neustart, Zeitzonenwechsel und Uhrkorrektur.
 */
object Planner {
    const val MINUTE = 60_000L
    /** So lange wird ein verpasster Wecker (Uhr aus, Neustart) noch nachgeholt. */
    const val GRACE = 60 * MINUTE
    /** Messung beginnt spätestens so lange vor dem Weckfenster, damit es Vergleichswerte gibt. */
    const val BASELINE = 90 * MINUTE
    const val WATCHDOG = MINUTE
    /** So oft wird nachts geprüft, ob die Messung noch läuft; im Weckfenster häufiger. */
    const val TRACK_CHECK = 15 * MINUTE
    const val TRACK_CHECK_WINDOW = 3 * MINUTE
    /** "Gute Nacht" ergibt nur Sinn, wenn die Weckzeit höchstens so weit weg ist. */
    const val NIGHT_MAX = 16 * 60 * MINUTE

    fun nightPossible(s: Schedule, now: Long): Boolean =
        s.snooze == null && s.track == null && s.deadline != null && s.deadline - now <= NIGHT_MAX

    /** Erste Klingelzeit strikt nach [after]. */
    fun nextDeadline(config: AlarmConfig, after: Long, zone: ZoneId): Long? {
        if (!config.enabled) return null
        val from = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        for (i in 0L..15L) {
            val day = from.plusDays(i)
            if (!config.ringsOn(day.dayOfWeek)) continue
            val m = config.minuteOn(day.dayOfWeek)
            // Nicht existierende Zeiten (Sommerzeit) verschiebt ZonedDateTime um die Lücke nach vorn.
            val t = ZonedDateTime.of(day.atTime(m / 60, m % 60), zone).toInstant().toEpochMilli()
            if (t > after && t != config.skipAt) return t
        }
        return null
    }

    /** Tag, dessen Zeit die nächste Klingelzeit bestimmt, auch bei ausgeschaltetem Wecker. */
    fun nextDay(config: AlarmConfig, now: Long, zone: ZoneId): DayOfWeek? =
        nextDeadline(config.copy(enabled = true, skipAt = 0), now, zone)?.let { Instant.ofEpochMilli(it).atZone(zone).dayOfWeek }

    fun plan(config: AlarmConfig, state: AlarmState, now: Long, zone: ZoneId): Schedule {
        val s = planWithoutWatchdog(config, state, now, zone)
        val next = if (s.ringNow != null) now else listOfNotNull(s.deadline, s.testDeadline, s.snooze).minOrNull()
        val bedtime = s.deadline?.minus(config.goalMinutes * MINUTE)
        return s.copy(
            watchdog = next?.plus(WATCHDOG),
            bedtime = bedtime,
            reminder = bedtime?.takeIf { config.bedtimeReminder && it > now && state.nightForDeadline != s.deadline },
        )
    }

    private fun planWithoutWatchdog(config: AlarmConfig, state: AlarmState, now: Long, zone: ZoneId): Schedule {
        val regular = nextDeadline(config, maxOf(state.handledUntil, now - GRACE), zone)
        val test = state.test?.takeIf { it.deadline > now - GRACE }
        var s = Schedule(
            deadline = regular?.takeIf { it > now },
            testDeadline = test?.deadline?.takeIf { it > now },
        )
        fun ring(reason: RingReason, deadline: Long, isTest: Boolean) =
            s.copy(ringNow = reason, ringDeadline = deadline, ringIsTest = isTest)
        fun due(deadline: Long) = if (now - deadline < MINUTE / 2) RingReason.DEADLINE else RingReason.MISSED

        when (state.phase) {
            Phase.RINGING -> return ring(RingReason.RESUMED, state.activeDeadline, state.activeIsTest)
            Phase.SNOOZED -> {
                if (state.snoozeUntil <= now) return ring(RingReason.SNOOZE, state.activeDeadline, state.activeIsTest)
                s = s.copy(snooze = state.snoozeUntil)
                // Vor der Deadline geschlummert: sie bleibt die Grenze und bricht das Schlummern ab.
                if (state.activeDeadline in (state.ringStartedAt + 1)..now) {
                    return ring(due(state.activeDeadline), state.activeDeadline, state.activeIsTest)
                }
                if (regular != null && regular <= now && regular != state.activeDeadline) {
                    return ring(due(regular), regular, false)
                }
                return s
            }
            Phase.IDLE -> Unit
        }
        if (regular != null && regular <= now) return ring(due(regular), regular, false)
        if (test != null && test.deadline <= now) return ring(if (test.nap) RingReason.NAP else RingReason.TEST, test.deadline, true)

        if (test != null && !test.nap) {
            return s.copy(track = NightPlan(test.startedAt, test.windowStart, test.deadline, true))
        }
        if (regular != null) {
            val windowStart = regular - config.windowMinutes * MINUTE
            val manual = state.nightForDeadline == regular
            val trackStart = if (manual) now else windowStart - BASELINE
            // Ohne Weckfenster nur messen, wenn ausdrücklich gewünscht.
            if (manual || config.windowMinutes > 0) {
                s = if (now >= trackStart) s.copy(
                    track = NightPlan(trackStart, windowStart, regular, false),
                    trackStart = (if (now >= windowStart) now + TRACK_CHECK_WINDOW else minOf(windowStart, now + TRACK_CHECK)).takeIf { it < regular },
                )
                else s.copy(trackStart = trackStart)
            }
        }
        return s
    }

    /** Klingeln oder Schlummern, das durch eine lange ausgeschaltete Uhr sinnlos geworden ist. */
    fun expired(s: AlarmState, now: Long): Boolean =
        s.phase != Phase.IDLE && now > maxOf(s.activeDeadline, s.ringStartedAt, s.snoozeUntil) + GRACE

    // --- Zustandsübergänge ---

    fun ringing(state: AlarmState, deadline: Long, isTest: Boolean, now: Long): AlarmState = state.copy(
        phase = Phase.RINGING, activeDeadline = deadline, activeIsTest = isTest, ringStartedAt = now, snoozeUntil = 0,
    )

    fun snoozed(state: AlarmState, now: Long, duration: Long): AlarmState =
        if (state.phase == Phase.IDLE) state
        else state.copy(phase = Phase.SNOOZED, ringStartedAt = now, snoozeUntil = now + duration)

    /** Ausgeschaltet: diese Klingelzeit ist erledigt, einmalige Wecker werden deaktiviert. */
    fun dismissed(config: AlarmConfig, state: AlarmState, now: Long): Pair<AlarmConfig, AlarmState> {
        if (state.phase == Phase.IDLE) return config to state
        val base = state.copy(phase = Phase.IDLE, activeDeadline = 0, activeIsTest = false, ringStartedAt = 0, snoozeUntil = 0)
        if (state.activeIsTest) return config to base.copy(test = null)
        val next = base.copy(handledUntil = maxOf(state.activeDeadline, now), nightForDeadline = 0,
            // Ein Nickerchen, das der echte Wecker abgelöst hat, darf nicht gleich danach wieder klingeln.
            test = state.test?.takeIf { it.deadline > now },
        )
        return (if (config.once) config.copy(enabled = false) else config) to next
    }

    /**
     * Neue Einstellung übernehmen. Eine geänderte Weckzeit gilt ab jetzt und holt nichts nach.
     * Was die Änderung nicht betrifft, bleibt: eine heute schon früh ausgeschaltete Klingelzeit und die laufende Messung.
     */
    fun edited(old: AlarmConfig, new: AlarmConfig, state: AlarmState, now: Long, zone: ZoneId): AlarmState {
        if (old.sameTiming(new)) return state
        val keepRinging = state.phase != Phase.IDLE && (new.enabled || state.activeIsTest)
        val done = state.handledUntil.takeIf { it > now && old.enabled && nextDeadline(new, it - 1, zone) == it }
        val handled = done ?: now
        val night = state.nightForDeadline.takeIf { it != 0L && nextDeadline(new, handled, zone) == it } ?: 0
        val base = state.copy(handledUntil = handled, nightForDeadline = night)
        return if (keepRinging || state.phase == Phase.IDLE) base
        else base.copy(phase = Phase.IDLE, activeDeadline = 0, activeIsTest = false, ringStartedAt = 0, snoozeUntil = 0)
    }
}
