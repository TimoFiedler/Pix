package io.github.timofiedler.sleepalarm.ui

import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val Night = Color(0xFF2F4A8A)
val Alarm = Color(0xFFB3261E)
val Accent = Color(0xFF9DB7FF)
val Good = Color(0xFF7FD69A)
val Warn = Color(0xFFFFB74D)

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_HM = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.GERMAN)

fun formatTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HM)
fun formatDayTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DAY_HM)

fun formatRemaining(ms: Long): String {
    val min = (ms + 59_999) / 60_000
    return when {
        min < 60 -> "in $min min"
        min < 48 * 60 -> "in ${min / 60} h ${min % 60} min"
        else -> "in ${min / 1440} Tagen"
    }
}
