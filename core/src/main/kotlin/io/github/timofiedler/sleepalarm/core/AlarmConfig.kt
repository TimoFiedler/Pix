package io.github.timofiedler.sleepalarm.core

import java.time.DayOfWeek

enum class Sensitivity { LOW, MEDIUM, HIGH }

enum class VibrationStyle { SOFT, STRONG, HEARTBEAT }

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
    /** Zeitpunkt der letzten Änderung; bei Uhr/Handy-Konflikt gewinnt der größere Wert. */
    val updatedAt: Long = 0,
) {
    val once: Boolean get() = days and ALL_DAYS == 0

    fun ringsOn(day: DayOfWeek): Boolean = once || days and (1 shl (day.value - 1)) != 0

    fun toggled(day: DayOfWeek): AlarmConfig = copy(days = days xor (1 shl (day.value - 1)))

    /** Ändert sich, wann geklingelt wird? */
    fun sameTiming(o: AlarmConfig): Boolean =
        enabled == o.enabled && hour == o.hour && minute == o.minute && days == o.days

    fun encode(): String = listOf(
        "enabled" to enabled, "hour" to hour, "minute" to minute, "days" to days,
        "window" to windowMinutes, "sensitivity" to sensitivity.name, "sound" to sound,
        "heartRate" to heartRate, "vibration" to vibration.name, "goal" to goalMinutes,
        "bedtime" to bedtimeReminder, "updatedAt" to updatedAt,
    ).joinToString(";") { "${it.first}=${it.second}" }

    companion object {
        const val ALL_DAYS = 0b1111111
        const val WORKDAYS = 0b0011111
        val WINDOWS = listOf(0, 10, 20, 30, 45, 60)
        val GOALS = 5 * 60..10 * 60
        const val GOAL_STEP = 15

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
                updatedAt = m["updatedAt"]?.toLongOrNull() ?: d.updatedAt,
            )
        }
    }
}
