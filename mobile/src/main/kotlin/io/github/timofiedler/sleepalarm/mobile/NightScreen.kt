package io.github.timofiedler.sleepalarm.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.timofiedler.sleepalarm.core.NightLog
import kotlin.math.abs

/** Bewegung und Puls untereinander mit gemeinsamer Zeitachse; bewusst keine zweite y-Achse. */
@Composable
fun NightScreen(n: NightLog, back: () -> Unit, share: () -> Unit) {
    var touched by remember { mutableStateOf<Long?>(null) }
    val dark = isSystemInDarkTheme()
    val motion = if (dark) Color(0xFF338CED) else Color(0xFF257DE0)
    val pulse = if (dark) Color(0xFFE76624) else Color(0xFFF47230)
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(format(n.plan.deadline, "EEEE, d. MMMM"), style = MaterialTheme.typography.headlineSmall)
        Text(summary(n))

        val start = n.plan.trackStart; val end = maxOf(n.end, n.plan.deadline, start + 60_000)
        val bars = remember(n) { bin(n.epochs.map { it.endMs to it.activity }, start, end, 90) }
        Text("Bewegung", style = MaterialTheme.typography.titleMedium)
        Text(
            touched?.let { t -> "${format(t, "HH:mm")}: ${bars.minByOrNull { abs(it.first - t) }?.second?.toInt() ?: "–"} mg·s" }
                ?: "Stärkste Bewegung je Abschnitt in mg·s, Weckfenster hinterlegt",
            style = MaterialTheme.typography.bodySmall,
        )
        Plot("Bewegung über die Nacht", n, start, end, 0f, maxOf(200f, bars.maxOfOrNull { it.second } ?: 0f), touched, { touched = it }) { x, y ->
            val w = maxOf(2f, size.width / 90 - 2.dp.toPx())
            for ((t, v) in bars) if (v > 0) {
                val top = y(v)
                drawRoundRect(motion, Offset(x(t) - w / 2, top), Size(w, y(0f) - top), CornerRadius(minOf(w / 2, 4.dp.toPx())))
            }
        }

        if (n.pulse.isNotEmpty()) {
            Text("Puls", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            Text(
                touched?.let { t -> n.pulse.minByOrNull { abs(it.first - t) }!!.let { "${format(it.first, "HH:mm")}: ${it.second.toInt()} Schläge/min" } }
                    ?: "Schläge pro Minute, ${n.pulse.minOf { it.second }.toInt()} bis ${n.pulse.maxOf { it.second }.toInt()}",
                style = MaterialTheme.typography.bodySmall,
            )
            val lo = (n.pulse.minOf { it.second } - 5).coerceAtLeast(0f); val hi = n.pulse.maxOf { it.second } + 5
            Plot("Puls über die Nacht", n, start, end, lo, hi, touched, { touched = it }) { x, y ->
                val path = Path()
                n.pulse.forEachIndexed { i, (t, v) ->
                    // Lücken in der Messung nicht überbrücken
                    if (i == 0 || t - n.pulse[i - 1].first > 15 * 60_000) path.moveTo(x(t), y(v)) else path.lineTo(x(t), y(v))
                }
                drawPath(path, pulse, style = Stroke(2.dp.toPx()))
                if (n.pulse.size < 4) n.pulse.forEach { (t, v) -> drawCircle(pulse, 4.dp.toPx(), Offset(x(t), y(v))) }
            }
        }

        Text("Verlauf", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        n.events.forEach { (t, e) -> Text("${format(t, "HH:mm:ss")}  ${eventText(e)}", style = MaterialTheme.typography.bodyMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(share) { Text("Als CSV teilen") }
            TextButton(back) { Text("Zurück") }
        }
    }
}

fun eventText(e: String): String = when {
    e.startsWith("smart ") -> "Leichter Schlaf erkannt (${e.removePrefix("smart ")})"
    e == "ring SMART" -> "Früh geweckt"
    e == "ring SNOOZE" -> "Klingelt nach Schlummern"
    e.startsWith("ring ") -> "Klingelt zur Weckzeit"
    e == "snooze user" -> "Schlummern"
    e == "dismiss user" -> "Ausgeschaltet"
    e.endsWith(" timeout") -> "Keine Reaktion"
    e.startsWith("battery ") -> "Messung beendet, Akku bei ${e.removePrefix("battery ")} %"
    else -> e
}

/** Höchstwert je Zeitabschnitt, damit kurze Bewegungen beim Verdichten nicht verschwinden. */
fun bin(values: List<Pair<Long, Float>>, start: Long, end: Long, count: Int): List<Pair<Long, Float>> {
    val width = (end - start).toDouble() / count
    return values.filter { it.first in start..end }
        .groupBy { ((it.first - start) / width).toInt().coerceIn(0, count - 1) }
        .map { (i, v) -> (start + ((i + .5) * width).toLong()) to v.maxOf { it.second } }.sortedBy { it.first }
}

@Composable
private fun Plot(
    description: String, n: NightLog, start: Long, end: Long, lo: Float, hi: Float,
    touched: Long?, onTouch: (Long?) -> Unit,
    marks: DrawScope.(x: (Long) -> Float, y: (Float) -> Float) -> Unit,
) {
    val measure = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = ink.copy(alpha = .2f)
    val window = MaterialTheme.colorScheme.primary.copy(alpha = .14f)
    Canvas(
        Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = description }
            .pointerInput(start, end) {
                awaitEachGesture {
                    // Tippen oder Wischen zeigt den Wert; die Seite bleibt scrollbar.
                    fun at(px: Float) = start + ((px / size.width).coerceIn(0f, 1f) * (end - start)).toLong()
                    onTouch(at(awaitFirstDown(requireUnconsumed = false).position.x))
                    do {
                        val e = awaitPointerEvent()
                        e.changes.firstOrNull()?.let { onTouch(at(it.position.x)) }
                    } while (e.changes.any { it.pressed })
                }
            },
    ) {
        val bottom = size.height - 20.dp.toPx(); val top = 8.dp.toPx()
        val x = { t: Long -> (t - start).toFloat() / (end - start) * size.width }
        val y = { v: Float -> bottom - (v - lo) / (hi - lo) * (bottom - top) }
        drawRect(window, Offset(x(n.plan.windowStart), top), Size((x(n.plan.deadline) - x(n.plan.windowStart)).coerceAtLeast(0f), bottom - top))
        for (v in listOf(lo, (lo + hi) / 2, hi)) {
            drawLine(grid, Offset(0f, y(v)), Offset(size.width, y(v)))
            if (v > lo) label(measure, "${v.toInt()}", Offset(2.dp.toPx(), y(v)), ink)
        }
        marks(x, y)
        touched?.let { drawLine(ink, Offset(x(it), top), Offset(x(it), bottom), 1.dp.toPx()) }
        val step = listOf(600_000L, 1_800_000, 3_600_000, 7_200_000, 14_400_000).first { (end - start) / it <= 5 || it == 14_400_000L }
        var t = (start / step + 1) * step
        while (t < end) { label(measure, format(t, "HH:mm"), Offset(x(t), bottom + 3.dp.toPx()), ink, center = true); t += step }
    }
}

private fun DrawScope.label(m: TextMeasurer, text: String, at: Offset, color: Color, center: Boolean = false) {
    val r = m.measure(text, TextStyle(color = color, fontSize = 11.sp))
    val x = (if (center) at.x - r.size.width / 2 else at.x).coerceIn(0f, maxOf(0f, size.width - r.size.width))
    drawText(r, topLeft = Offset(x, at.y))
}
