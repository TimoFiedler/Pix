package io.github.timofiedler.sleepalarm.core

import java.time.DayOfWeek

enum class Sensitivity { LOW, MEDIUM, HIGH }

/** Reihenfolge nicht ändern: Die Namen stehen in gespeicherten Einstellungen. */
enum class VibrationStyle { SOFT, STRONG, HEARTBEAT, WAVE, KNOCK, CLIMB, RAPID, SOS }

enum class AlarmTone { CLASSIC, SUNRISE, BELLS, BIRDS, KALIMBA, DIGITAL, WAVES, FANFARE }

/** Vom Nutzer eingestellter Wecker. [days] ist eine Bitmaske (Bit 0 = Montag); 0 = einmalig. */
data class AlarmConfig(
    val enabled: Boolean = false,
    val hour: Int = 6,
    val minute: Int = 30,
    val days: Int = ALL_DAYS,
    val windowMinutes: Int = 30,
    val sensitivity: Sensitivity = Sensitivity.MEDIUM,
    val sound: Boolean = true,
    val heartRate: Boolean = false,
    val vibration: VibrationStyle = VibrationStyle.STRONG,
    /** Gewünschte Schlafdauer; daraus folgt die empfohlene Schlafenszeit. */
    val goalMinutes: Int = 8 * 60,
    val bedtimeReminder: Boolean = false,
    val tone: AlarmTone = AlarmTone.CLASSIC,
    /** So viele Sekunden nach der Vibration setzt der Ton ein. */
    val toneDelay: Int = 20,
    /** Weckerlautstärke in Prozent; 0 = wie an der Uhr eingestellt, aber mindestens [MIN_VOLUME]. */
    val volume: Int = 0,
    val snoozeMinutes: Int = 5,
    /** Abweichende Weckzeit je Wochentag (0 = Montag) in Minuten seit Mitternacht. */
    val dayTimes: Map<Int, Int> = emptyMap(),
    /** Genau diese Klingelzeit fällt aus. Ändert sich die Weckzeit, passt sie nicht mehr und es klingelt. */
    val skipAt: Long = 0,
    /** Zeitpunkt der letzten Änderung; bei Uhr/Handy-Konflikt gewinnt der größere Wert. */
    val updatedAt: Long = 0,
) {
    val once: Boolean get() = days and ALL_DAYS == 0

    fun ringsOn(day: DayOfWeek): Boolean = once || days and (1 shl (day.value - 1)) != 0

    /** Vorlieben aus einer Sicherung; Weckzeiten, Tage und Ein/Aus bleiben unverändert. */
    fun withPreferencesOf(o: AlarmConfig): AlarmConfig = copy(
        windowMinutes = o.windowMinutes, sensitivity = o.sensitivity, sound = o.sound, heartRate = o.heartRate, vibration = o.vibration,
        goalMinutes = o.goalMinutes, bedtimeReminder = o.bedtimeReminder, tone = o.tone, toneDelay = o.toneDelay, volume = o.volume, snoozeMinutes = o.snoozeMinutes,
    )

    /** Weckzeit an diesem Tag in Minuten seit Mitternacht. */
    fun minuteOn(day: DayOfWeek): Int = (if (once) null else dayTimes[day.value - 1]) ?: (hour * 60 + minute)

    /** Nach einer Änderung: Wer den Wecker wieder einschaltet, will geweckt werden, auch wenn vorher übersprungen wurde. */
    fun changedFrom(old: AlarmConfig): AlarmConfig = if (enabled && !old.enabled) copy(skipAt = 0) else this

    /** Neue Weckzeit: für einen Tag mit eigener Zeit nur dort, sonst allgemein. Schaltet den Wecker ein. */
    fun withTime(day: DayOfWeek?, hour: Int, minute: Int): AlarmConfig {
        val i = day?.let { it.value - 1 }
        return if (!once && i != null && i in dayTimes) copy(dayTimes = dayTimes + (i to hour * 60 + minute), enabled = true)
        else copy(hour = hour, minute = minute, enabled = true)
    }

    /** Eigene Zeit für einen Tag setzen; null = wieder die allgemeine Zeit. */
    fun withDayTime(day: DayOfWeek, minuteOfDay: Int?): AlarmConfig =
        copy(dayTimes = if (minuteOfDay == null) dayTimes - (day.value - 1) else dayTimes + (day.value - 1 to minuteOfDay))

    fun toggled(day: DayOfWeek): AlarmConfig = copy(days = days xor (1 shl (day.value - 1)))

    /** Ändert sich, wann geklingelt wird? */
    fun sameTiming(o: AlarmConfig): Boolean =
        enabled == o.enabled && hour == o.hour && minute == o.minute && days == o.days &&
            dayTimes == o.dayTimes && skipAt == o.skipAt

    fun encode(): String = listOf(
        "enabled" to enabled, "hour" to hour, "minute" to minute, "days" to days,
        "window" to windowMinutes, "sensitivity" to sensitivity.name, "sound" to sound,
        "heartRate" to heartRate, "vibration" to vibration.name, "goal" to goalMinutes,
        "bedtime" to bedtimeReminder, "tone" to tone.name, "toneDelay" to toneDelay, "volume" to volume,
        "snooze" to snoozeMinutes, "dayTimes" to dayTimes.toSortedMap().entries.joinToString("|") { "${it.key}:${it.value}" },
        "skip" to skipAt, "updatedAt" to updatedAt,
    ).joinToString(";") { "${it.first}=${it.second}" }

    companion object {
        const val MIN_VOLUME = 70
        const val ALL_DAYS = 0b1111111
        const val WORKDAYS = 0b0011111
        val WINDOWS = listOf(0, 10, 20, 30, 45, 60)
        val GOALS = 5 * 60..10 * 60
        const val GOAL_STEP = 15
        val TONE_DELAYS = listOf(0, 10, 20, 60)
        val SNOOZES = listOf(3, 5, 10, 15)
        val NAPS = listOf(10, 20, 30, 45, 60, 90)

        /** Unbekannte Felder werden ignoriert, fehlende oder unsinnige durch Standardwerte ersetzt. */
        fun decode(text: String?): AlarmConfig {
            val d = AlarmConfig()
            val m = text.orEmpty().split(';').mapNotNull {
                val i = it.indexOf('=')
                if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
            }.toMap()
            return AlarmConfig(
                enabled = m["enabled"]?.toBooleanStrictOrNull() ?: d.enabled,
                hour = m["hour"]?.toIntOrNull()?.takeIf { it in 0..23 } ?: d.hour,
                minute = m["minute"]?.toIntOrNull()?.takeIf { it in 0..59 } ?: d.minute,
                days = m["days"]?.toIntOrNull()?.takeIf { it in 0..ALL_DAYS } ?: d.days,
                windowMinutes = m["window"]?.toIntOrNull()?.takeIf { it in 0..120 } ?: d.windowMinutes,
                sensitivity = Sensitivity.entries.firstOrNull { it.name == m["sensitivity"] } ?: d.sensitivity,
                sound = m["sound"]?.toBooleanStrictOrNull() ?: d.sound,
                heartRate = m["heartRate"]?.toBooleanStrictOrNull() ?: d.heartRate,
                vibration = VibrationStyle.entries.firstOrNull { it.name == m["vibration"] } ?: d.vibration,
                goalMinutes = m["goal"]?.toIntOrNull()?.takeIf { it in GOALS } ?: d.goalMinutes,
                bedtimeReminder = m["bedtime"]?.toBooleanStrictOrNull() ?: d.bedtimeReminder,
                tone = AlarmTone.entries.firstOrNull { it.name == m["tone"] } ?: d.tone,
                toneDelay = m["toneDelay"]?.toIntOrNull()?.takeIf { it in 0..300 } ?: d.toneDelay,
                volume = m["volume"]?.toIntOrNull()?.takeIf { it == 0 || it in 10..100 } ?: d.volume,
                snoozeMinutes = m["snooze"]?.toIntOrNull()?.takeIf { it in 1..30 } ?: d.snoozeMinutes,
                dayTimes = m["dayTimes"].orEmpty().split('|').mapNotNull { e ->
                    val k = e.substringBefore(':').toIntOrNull(); val v = e.substringAfter(':', "").toIntOrNull()
                    if (k in 0..6 && v in 0 until 24 * 60) k!! to v!! else null
                }.toMap(),
                skipAt = m["skip"]?.toLongOrNull() ?: d.skipAt,
                updatedAt = m["updatedAt"]?.toLongOrNull() ?: d.updatedAt,
            )
        }
    }
}
