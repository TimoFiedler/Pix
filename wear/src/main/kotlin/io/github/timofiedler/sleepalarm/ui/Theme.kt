package io.github.timofiedler.sleepalarm.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography
import androidx.wear.compose.material3.dynamicColorScheme
import io.github.timofiedler.sleepalarm.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val PixFont = FontFamily(
    Font(R.font.pix_regular, FontWeight.Normal),
    Font(R.font.pix_medium, FontWeight.Medium),
    Font(R.font.pix_bold, FontWeight.Bold),
)

/** Farben des Icons; gelten, wenn das Zifferblatt keine eigenen vorgibt. */
private val PixColors = ColorScheme(
    primary = Color(0xFFC3C8FF), primaryDim = Color(0xFFA5ACF2), primaryContainer = Color(0xFF353F8F),
    onPrimary = Color(0xFF1B2470), onPrimaryContainer = Color(0xFFE0E2FF),
    secondary = Color(0xFFC7C9DD), secondaryDim = Color(0xFFABADC1), secondaryContainer = Color(0xFF3A3D50),
    onSecondary = Color(0xFF242738), onSecondaryContainer = Color(0xFFE3E5F9),
    tertiary = Color(0xFFFFB59D), tertiaryDim = Color(0xFFE79A81), tertiaryContainer = Color(0xFF7A3520),
    onTertiary = Color(0xFF4A1705), onTertiaryContainer = Color(0xFFFFDBCF),
)

@Composable
fun PixTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = dynamicColorScheme(LocalContext.current) ?: PixColors,
    typography = Typography(defaultFontFamily = PixFont),
    content = content,
)

/** Kleine Uhren (41 mm) haben rund 192 dp Breite, große (45 mm) rund 227 dp. */
@Composable
fun smallWatch(): Boolean = LocalConfiguration.current.screenWidthDp < 210

/** Führt [action] mit spürbarer Rückmeldung am Handgelenk aus. */
@Composable
fun haptic(type: HapticFeedbackType = HapticFeedbackType.ContextClick, action: () -> Unit): () -> Unit {
    val h = LocalHapticFeedback.current
    return { h.performHapticFeedback(type); action() }
}

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("EEEE", Locale.GERMAN)

private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

fun dayOf(ms: Long): java.time.DayOfWeek = at(ms).dayOfWeek

fun formatTime(ms: Long): String = at(ms).format(HM)

/** "heute", "morgen" oder der Wochentag. */
fun formatDay(ms: Long, now: Long): String {
    val day = at(ms).toLocalDate(); val today: LocalDate = at(now).toLocalDate()
    return when (day) { today -> "heute"; today.plusDays(1) -> "morgen"; else -> at(ms).format(DAY) }
}

fun formatDuration(minutes: Int): String {
    val m = minutes.coerceAtLeast(0)
    return when {
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}
