package io.github.timofiedler.sleepalarm.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.timofiedler.sleepalarm.core.Mood
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.NightStats
import io.github.timofiedler.sleepalarm.core.Phase4
import io.github.timofiedler.sleepalarm.core.Sensitivity
import io.github.timofiedler.sleepalarm.core.SleepPhases
import io.github.timofiedler.sleepalarm.core.WindowCheck
import kotlin.math.abs
import kotlin.math.ceil

/** Bewegung und Puls untereinander mit gemeinsamer Zeitachse; bewusst keine zweite y-Achse. */
@Composable
fun NightScreen(n: NightLog, phases: SleepPhases?, sensitivity: Sensitivity, padding: PaddingValues, back: () -> Unit, share: () -> Unit) {
    var touched by remember(n) { mutableStateOf<Long?>(null) }
    val s = remember(n) { NightStats.of(n) }
    val start = n.plan.trackStart; val end = maxOf(n.end, n.plan.deadline, start + 60_000)
    val motion = MaterialTheme.colorScheme.primary
    val pulse = MaterialTheme.colorScheme.tertiary
    Page(format(n.plan.deadline, "EEE, d. MMMM"), padding) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val tiles = listOfNotNull(
                    Triple(R.drawable.ic_schedule, formatDuration(s.minutes), "gemessen"),
                    Triple(R.drawable.ic_nights_stay, s.calmPercent?.let { "$it %" } ?: "–", "ruhig"),
                    Triple(R.drawable.ic_directions_run, "${s.moves}", "Bewegungen"),
                    s.pulseAverage?.let { Triple(R.drawable.ic_ecg_heart, "$it", "Puls im Mittel, tiefster ${s.pulseLowest}") },
                    s.mood?.let { Triple(moodIcon(it), moodText(it), "so hast du dich gefühlt") },
                    s.wokenAt?.let { Triple(R.drawable.ic_alarm_on, format(it, "HH:mm"), if (s.minutesEarly > 0) "${s.minutesEarly} min früher geweckt" else "zur Weckzeit geweckt") },
                )
                tiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { (icon, value, label) -> Box(Modifier.weight(1f)) { StatTile(icon, value, label) } }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            }
        }
        if (phases != null) item { PhaseCard(phases, s) }
        item { WindowCard(WindowCheck.of(n, sensitivity), sensitivity) }
        item {
            PixCard {
                val bars = remember(n) { bin(n.epochs.map { it.endMs to it.activity }, start, end, 90) }
                Column {
                    Text("Bewegung", style = MaterialTheme.typography.titleLarge)
                    Text(
                        touched?.let { t -> "${format(t, "HH:mm")}: ${bars.minByOrNull { abs(it.first - t) }?.second?.toInt() ?: "–"} mg·s" }
                            ?: "In mg·s, Weckfenster hinterlegt. Tippen zeigt Werte.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Plot("Bewegung über die Nacht", n, start, end, 0f, (ceil(maxOf(200f, bars.maxOfOrNull { it.second } ?: 0f) / 200) * 200), touched, { touched = it }) { x, y ->
                    val w = maxOf(2f, size.width / 90 - 2.dp.toPx())
                    for ((t, v) in bars) if (v > 0) {
                        val top = y(v)
                        drawRoundRect(motion, Offset(x(t) - w / 2, top), Size(w, y(0f) - top), CornerRadius(minOf(w / 2, 4.dp.toPx())))
                    }
                }
            }
        }
        if (n.pulse.isNotEmpty()) item {
            PixCard {
                Column {
                    Text("Puls", style = MaterialTheme.typography.titleLarge)
                    Text(
                        touched?.let { t -> n.pulse.minByOrNull { abs(it.first - t) }!!.let { "${format(it.first, "HH:mm")}: ${it.second.toInt()} Schläge/min" } }
                            ?: "Schläge pro Minute, ${n.pulse.minOf { it.second }.toInt()} bis ${n.pulse.maxOf { it.second }.toInt()}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val lo = (n.pulse.minOf { it.second } - 5).coerceAtLeast(0f); val hi = n.pulse.maxOf { it.second } + 5
                Plot("Puls über die Nacht", n, start, end, lo, hi, touched, { touched = it }) { x, y ->
                    val path = Path()
                    n.pulse.forEachIndexed { i, (t, v) ->
                        // Lücken in der Messung nicht überbrücken
                        if (i == 0 || t - n.pulse[i - 1].first > 15 * 60_000) path.moveTo(x(t), y(v)) else path.lineTo(x(t), y(v))
                    }
                    drawPath(path, pulse, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    if (n.pulse.size < 4) n.pulse.forEach { (t, v) -> drawCircle(pulse, 4.dp.toPx(), Offset(x(t), y(v))) }
                }
            }
        }
        if (n.events.isNotEmpty()) item {
            PixCard {
                Text("Verlauf", style = MaterialTheme.typography.titleLarge)
                n.events.forEach { (t, e) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(format(t, "HH:mm"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(eventText(e), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(share) { Icon(painterResource(R.drawable.ic_share), null, Modifier.size(20.dp)); Text("  Als CSV teilen") }
                TextButton(back) { Text("Zurück") }
            }
        }
    }
}

private val PHASES = listOf(Phase4.AWAKE to "Wach", Phase4.REM to "Traum", Phase4.LIGHT to "Leicht", Phase4.DEEP to "Tief")

/** Phasen der Health-App: je Phase eine beschriftete Zeile, die Lage trägt die Aussage, nicht die Farbe. */
@Composable
private fun PhaseCard(p: SleepPhases, s: NightStats) = PixCard {
    val start = p.blocks.first().start; val end = p.blocks.maxOf { it.end }
    val woken = s.wokenAt
    val from = woken?.let { p.at(it - 60_000) }
    val c = MaterialTheme.colorScheme
    Column {
        Text("Schlafphasen", style = MaterialTheme.typography.titleLarge)
        Text(
            "Aus deiner Health-App" + when (from) {
                null -> ""
                Phase4.AWAKE -> ". Beim Klingeln warst du schon wach."
                Phase4.REM -> ". Geweckt aus dem Traumschlaf."
                Phase4.LIGHT -> ". Geweckt aus leichtem Schlaf."
                Phase4.DEEP -> ". Geweckt aus dem Tiefschlaf."
            }, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
        )
    }
    val minutes = p.minutes
    PHASES.forEach { (phase, label) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
            Canvas(Modifier.weight(1f).height(18.dp).semantics { contentDescription = "$label ${formatDuration(minutes.getValue(phase))}" }) {
                val x = { t: Long -> (t - start).toFloat() / (end - start) * size.width }
                drawLine(c.outlineVariant, Offset(0f, size.height / 2), Offset(size.width, size.height / 2))
                p.blocks.filter { it.phase == phase }.forEach {
                    drawRoundRect(c.primary, Offset(x(it.start), 0f), Size(maxOf(2.dp.toPx(), x(it.end) - x(it.start)), size.height), CornerRadius(4.dp.toPx()))
                }
                if (woken != null && woken in start..end) drawLine(c.tertiary, Offset(x(woken), 0f), Offset(x(woken), size.height), 2.dp.toPx())
            }
            Text(formatDuration(minutes.getValue(phase)), Modifier.width(76.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, color = c.onSurfaceVariant)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 84.dp), Arrangement.SpaceBetween) {
        Text(format(start, "HH:mm"), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        Text(format(end, "HH:mm"), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
    }
}

/** Beantwortet "Warum (nicht) früher?" in einem Satz und sagt, was hilft. */
fun windowText(w: WindowCheck, sensitivity: Sensitivity): Pair<String, String> = when (w.result) {
    WindowCheck.Result.EARLY -> "Früh geweckt" to if (w.byPulse) "Dein Puls war im Weckfenster anhaltend erhöht." else "Pix hat im Weckfenster Bewegung erkannt."
    WindowCheck.Result.OFF -> "Früh wecken war aus" to "Stelle unter „Wecker\" ein, wie viele Minuten vorher Pix wecken darf."
    WindowCheck.Result.NO_DATA -> "Messwerte fehlen" to "Im Weckfenster kamen nur ${w.coverage} % der Messwerte an. Leichter Schlaf ließ sich so nicht erkennen."
    WindowCheck.Result.BATTERY -> "Akku war fast leer" to "Pix hat die Messung beendet, damit der Wecker sicher klingelt."
    WindowCheck.Result.STILL -> "Du lagst ruhig" to "In den ${w.windowMinutes} min vor der Weckzeit gab es keine nennenswerte Bewegung (höchstens ${w.strongest} mg·s). " +
        if (sensitivity == Sensitivity.HIGH) "Ein größeres Weckfenster erhöht die Chance." else "Höhere Empfindlichkeit oder ein größeres Weckfenster erhöhen die Chance."
    WindowCheck.Result.MISSED -> if (w.byPulse) "Puls nicht genutzt" to "Ab ${format(w.wouldWake!!, "HH:mm")} war dein Puls anhaltend erhöht, geweckt wurde trotzdem nicht. Mit der jetzigen Erkennung klingelt Pix in so einem Moment."
    else "Bewegung nicht genutzt" to "Um ${format(w.wouldWake!!, "HH:mm")} hast du dich bewegt, geweckt wurde trotzdem nicht. Mit der jetzigen Erkennung klingelt Pix in so einem Moment."
}

@Composable
private fun WindowCard(w: WindowCheck, sensitivity: Sensitivity) = PixCard {
    val (title, text) = windowText(w, sensitivity)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Badge(R.drawable.ic_wb_twilight)
        Column {
            Text(if (w.result == WindowCheck.Result.EARLY) "Weckfenster" else "Warum nicht früher?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium)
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
    e.startsWith("mood ") -> Mood.entries.firstOrNull { "mood ${it.name}" == e }?.let { "Gefühlt: ${moodText(it)}" } ?: e
    e == "dismiss expired" -> "Abgebrochen, Uhr war zu lange aus"
    e.startsWith("measure ") -> "Messung gestartet"
    e == "stalled" -> "Sensor neu gestartet"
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
