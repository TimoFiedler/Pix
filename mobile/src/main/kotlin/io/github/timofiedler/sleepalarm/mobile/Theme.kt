package io.github.timofiedler.sleepalarm.mobile

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PixFont = FontFamily(
    Font(R.font.pix_regular, FontWeight.Normal), Font(R.font.pix_medium, FontWeight.Medium), Font(R.font.pix_bold, FontWeight.Bold),
)

private val PixType = Typography().run {
    fun TextStyle.pix(weight: FontWeight? = null) = copy(fontFamily = PixFont, fontWeight = weight ?: fontWeight)
    Typography(
        displayLarge.pix(FontWeight.Bold), displayMedium.pix(FontWeight.Bold), displaySmall.pix(FontWeight.Bold),
        headlineLarge.pix(FontWeight.Bold), headlineMedium.pix(FontWeight.Bold), headlineSmall.pix(FontWeight.Bold),
        titleLarge.pix(FontWeight.Bold), titleMedium.pix(FontWeight.Medium), titleSmall.pix(FontWeight.Medium),
        bodyLarge.pix(), bodyMedium.pix(), bodySmall.pix(), labelLarge.pix(FontWeight.Medium), labelMedium.pix(FontWeight.Medium), labelSmall.pix(FontWeight.Medium),
    )
}

private val Light = lightColorScheme(
    primary = Color(0xFF4C5BC4), onPrimary = Color.White, primaryContainer = Color(0xFFE0E2FF), onPrimaryContainer = Color(0xFF1B2470),
    secondaryContainer = Color(0xFFE3E5F9), onSecondaryContainer = Color(0xFF242738),
    tertiary = Color(0xFF9A4B32), tertiaryContainer = Color(0xFFFFDBCF), onTertiaryContainer = Color(0xFF4A1705),
    background = Color(0xFFFBF8FF), surface = Color(0xFFFBF8FF), surfaceContainer = Color(0xFFF0EEF8), surfaceContainerHigh = Color(0xFFEAE8F3),
    surfaceContainerHighest = Color(0xFFE4E2ED), surfaceContainerLow = Color(0xFFF5F2FC), onSurface = Color(0xFF1A1B23), onSurfaceVariant = Color(0xFF46475A),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFC3C8FF), onPrimary = Color(0xFF1B2470), primaryContainer = Color(0xFF353F8F), onPrimaryContainer = Color(0xFFE0E2FF),
    secondaryContainer = Color(0xFF3A3D50), onSecondaryContainer = Color(0xFFE3E5F9),
    tertiary = Color(0xFFFFB59D), tertiaryContainer = Color(0xFF7A3520), onTertiaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF12131A), surface = Color(0xFF12131A), surfaceContainer = Color(0xFF1E1F27), surfaceContainerHigh = Color(0xFF292A32),
    surfaceContainerHighest = Color(0xFF34343D), surfaceContainerLow = Color(0xFF1A1B23), onSurface = Color(0xFFE3E1EC), onSurfaceVariant = Color(0xFFC7C5D8),
)

/** Farben des Hintergrundbilds ab Android 12, sonst die des Icons. */
@Composable
fun PixTheme(dark: Boolean = isSystemInDarkTheme(), dynamic: Boolean = true, content: @Composable () -> Unit) {
    val c = LocalContext.current
    val colors = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colors, Shapes(medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(32.dp)), PixType, content)
}

fun format(ms: Long, pattern: String): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.GERMAN))

fun formatDuration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

/** Minuten seit Mitternacht als Uhrzeit. */
fun clock(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

fun formatDay(ms: Long): String {
    val day = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate(); val today = LocalDate.now()
    return when (day) { today -> "Heute"; today.plusDays(1) -> "Morgen"; else -> format(ms, "EEEE") }
}
