package io.github.timofiedler.sleepalarm.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.timofiedler.sleepalarm.core.Advice
import io.github.timofiedler.sleepalarm.core.Insight
import io.github.timofiedler.sleepalarm.core.Mood
import io.github.timofiedler.sleepalarm.core.NightStats
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.Rest
import io.github.timofiedler.sleepalarm.core.Sensitivity
import io.github.timofiedler.sleepalarm.core.WeekStats
import io.github.timofiedler.sleepalarm.design.CookieShape
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

fun moodText(m: Mood) = when (m) { Mood.TIRED -> "müde"; Mood.OKAY -> "okay"; Mood.FRESH -> "fit" }
fun moodIcon(m: Mood) = when (m) { Mood.TIRED -> R.drawable.ic_battery_low; Mood.OKAY -> R.drawable.ic_wb_twilight; Mood.FRESH -> R.drawable.ic_bolt }

@Composable
fun SleepTab(ui: UiState, actions: PhoneActions, padding: PaddingValues, open: (Long) -> Unit) {
    val stats = remember(ui.nights) { ui.nights.map(NightStats::of) }
    val week = remember(stats) { WeekStats.of(stats, System.currentTimeMillis(), ZoneId.systemDefault()) }
    Page("Schlaf", padding) {
        val last = stats.firstOrNull()
        if (last == null) {
            item {
                PixCard {
                    Box(Modifier.size(72.dp).clip(CookieShape()).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_bedtime), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text("Noch keine Nacht", style = MaterialTheme.typography.titleLarge)
                    Text("Tippe abends auf der Uhr auf „Gute Nacht\". Nach dem Ausschalten des Weckers erscheint die Nacht hier.")
                }
            }
            if (ui.health == HealthState.NOT_ALLOWED) item { HealthCard(ui, actions) }
            return@Page
        }
        item { LastNightCard(last) { open(last.deadline) } }
        if (ui.health != HealthState.UNAVAILABLE) item { HealthCard(ui, actions) }
        if (week.nights.isNotEmpty()) {
            item { WeekCard(week, ui.config.goalMinutes, open) }
            item { WeekTiles(week) }
        }
        val insights = Insight.of(stats, ui.config.goalMinutes, System.currentTimeMillis(), ZoneId.systemDefault())
        if (insights.isNotEmpty()) item {
            PixCard {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Badge(R.drawable.ic_lightbulb)
                    Text("Was auffällt", style = MaterialTheme.typography.titleLarge)
                }
                insights.forEach { Text(insightText(it), style = MaterialTheme.typography.bodyLarge) }
            }
        }
        item { Text("Alle Nächte", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.titleLarge) }
        items(stats.size) { i -> NightRow(stats[i]) { open(stats[i].deadline) } }
    }
}

fun insightText(i: Insight): String = when (i) {
    is Insight.Goal -> if (i.hit == 0) "Dein Schlafziel hast du in den letzten 7 Tagen noch nicht erreicht." else "Du hast dein Schlafziel in ${i.hit} von ${i.of} Nächten erreicht."
    is Insight.MoodSleep -> "Vor fitten Morgen hast du im Schnitt ${formatDuration(abs(i.minutes))} ${if (i.minutes > 0) "länger" else "kürzer"} geschlafen als vor müden."
    is Insight.Weekend -> "Am Wochenende klingelt es ${formatDuration(abs(i.minutes))} ${if (i.minutes > 0) "später" else "früher"} als unter der Woche."
    is Insight.Trend -> "Deine Nächte waren diese Woche ${if (i.points > 0) "ruhiger" else "unruhiger"} als letzte (${abs(i.points)} Prozentpunkte)."
    is Insight.Snoozing -> "Du schlummerst im Schnitt %.1f Mal pro Nacht. Eine frühere Schlafenszeit könnte helfen.".format(Locale.GERMAN, i.tenths / 10f)
}

private val LEVELS = listOf("niedrig", "mittel", "hoch")

/** Verbindung zu den Schlafphasen der Health-App und was Pix daraus für dich ableitet. */
@Composable
private fun HealthCard(ui: UiState, actions: PhoneActions) {
    val pairs = remember(ui.nights, ui.phases) { ui.nights.mapNotNull { n -> ui.phases[n.plan.deadline]?.let { n to it } } }
    val advice = remember(pairs) { Advice.of(pairs) }
    val best = advice?.best
    PixCard {
        when {
            ui.health == HealthState.NOT_ALLOWED -> {
                HealthHead("Schlafphasen dazuholen", "Pix kann die Phasen deiner Health-App lesen, sie hier zeigen und daraus lernen, wann du gut zu wecken bist.")
                Button(actions.connectHealth, Modifier.fillMaxWidth()) { Text("Verbinden") }
            }
            ui.phases.isEmpty() -> {
                HealthHead("Noch keine Schlafphasen", "Öffne morgens zuerst deine Health-App, damit sie die Nacht lädt, und lass sie Schlaf mit Health Connect synchronisieren.")
                FilledTonalButton(actions.openHealth, Modifier.fillMaxWidth()) { Text("Health Connect öffnen") }
            }
            advice == null -> HealthHead("Pix lernt noch", "${Advice.usable(pairs)} von ${Advice.MIN_NIGHTS} vollständigen Nächten mit Schlafphasen. Danach schlägt Pix die passende Empfindlichkeit vor.")
            best == null -> HealthHead("Noch kein klarer Vorschlag", "In ${advice.nights} Nächten hätte keine Einstellung überwiegend zu einem guten Zeitpunkt geweckt. Ein größeres Weckfenster oder die Pulsmessung können helfen.")
            best == ui.config.sensitivity -> HealthHead("Empfindlichkeit passt", adviceText(advice, best))
            else -> {
                HealthHead("Besser: ${LEVELS[best.ordinal]}", adviceText(advice, best))
                Button({ actions.change { it.copy(sensitivity = best) } }, Modifier.fillMaxWidth()) { Text("Empfindlichkeit übernehmen") }
            }
        }
    }
}

fun adviceText(a: Advice, s: Sensitivity): String {
    val good = a.good.getValue(s); val deep = a.deep.getValue(s)
    return "Mit „${LEVELS[s.ordinal]}\" hätte Pix in $good von ${a.known.getValue(s)} Nächten früh und nicht aus dem Tiefschlaf geweckt" +
        if (deep > 0) ", in $deep aus dem Tiefschlaf." else "."
}

@Composable
private fun HealthHead(title: String, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Badge(R.drawable.ic_ecg_heart)
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LastNightCard(s: NightStats, onClick: () -> Unit) = PixCard(MaterialTheme.colorScheme.primaryContainer, onClick) {
    val on = MaterialTheme.colorScheme.onPrimaryContainer
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Box(Modifier.size(104.dp).clip(CookieShape()).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.calmPercent?.let { "$it %" } ?: "–", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimary)
                Text("ruhig", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(format(s.deadline, "EEEE, d. MMMM"), style = MaterialTheme.typography.labelLarge, color = on)
            Text(formatDuration(s.minutes), style = MaterialTheme.typography.headlineMedium, color = on)
            Text(wakeText(s), style = MaterialTheme.typography.bodyMedium, color = on)
        }
    }
    RestStrip(s, 36)
}

fun wakeText(s: NightStats): String = when {
    s.wokenAt == null -> "Kein Klingeln aufgezeichnet"
    s.minutesEarly > 0 -> "Um ${format(s.wokenAt!!, "HH:mm")} geweckt, ${s.minutesEarly} min früher"
    else -> "Um ${format(s.wokenAt!!, "HH:mm")} zur Weckzeit geweckt"
}

/** Verlauf der Nacht. Höhe und Farbe sagen dasselbe, damit Farbe nie allein trägt. */
@Composable
fun RestStrip(s: NightStats, height: Int) {
    if (s.blocks.isEmpty()) return
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(height.dp).semantics { contentDescription = "Verlauf: ${s.moves} Bewegungen" },
        Arrangement.spacedBy(1.dp), Alignment.Bottom,
    ) {
        s.blocks.forEach { b ->
            val (h, color) = when (b.rest) { Rest.CALM -> .3f to c.primary.copy(alpha = .45f); Rest.LIGHT -> .6f to c.primary; Rest.RESTLESS -> 1f to c.tertiary }
            Box(Modifier.weight((b.end - b.start).toFloat()).fillMaxHeight(h).clip(RoundedCornerShape(4.dp)).background(color))
        }
    }
}

/** Messdauer der letzten sieben Tage; Antippen zeigt den Wert, nochmals Antippen öffnet die Nacht. */
@Composable
private fun WeekCard(w: WeekStats, goal: Int, open: (Long) -> Unit) = PixCard {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    // Mehrere Messungen an einem Tag: die längste zählt
    val byDay = w.nights.groupBy { Instant.ofEpochMilli(it.deadline).atZone(zone).toLocalDate() }.mapValues { (_, n) -> n.maxBy { it.minutes } }
    // Nur eine künftige Weckzeit (früh geweckt) kann auf morgen fallen; die Woche endet dann dort.
    val lastDay = maxOf(today, byDay.keys.max())
    val days = (6L downTo 0L).map { lastDay.minusDays(it) }
    var selected by remember(w) { mutableStateOf(byDay.keys.max()) }
    val c = MaterialTheme.colorScheme
    val top = maxOf(goal, w.nights.maxOf { it.minutes }) * 1.1f
    val chosen = byDay[selected]
    Column {
        Text("Letzte 7 Tage", style = MaterialTheme.typography.titleLarge)
        Text(
            if (chosen == null) "Keine Messung" else "${format(chosen.deadline, "EEEE")}: ${formatDuration(chosen.minutes)}",
            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
        )
    }
    Box(Modifier.fillMaxWidth().height(CHART.dp)) {
        val goalY = (CHART * (1 - goal / top)).dp
        Box(Modifier.fillMaxWidth().offset(y = goalY).height(1.dp).background(c.outline))
        Row(Modifier.fillMaxWidth().height(CHART.dp), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
            days.forEach { d ->
                val n = byDay[d]
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = n != null) { if (selected == d) open(n!!.deadline) else selected = d }
                        .semantics { contentDescription = if (n == null) "keine Messung" else formatDuration(n.minutes) },
                    Alignment.BottomCenter,
                ) {
                    if (n != null) Box(
                        Modifier.width(24.dp).fillMaxHeight((n.minutes / top).coerceIn(.02f, 1f)).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(if (d == selected) c.primary else c.primary.copy(alpha = .45f)),
                    )
                }
            }
        }
        Text("Ziel ${formatDuration(goal)}", Modifier.offset(y = goalY + 2.dp).background(c.surfaceContainer), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        days.forEach { d ->
            Text(listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")[d.dayOfWeek.ordinal], Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.labelMedium, color = if (d == selected) c.onSurface else c.onSurfaceVariant)
        }
    }
}

private const val CHART = 150f

@Composable
private fun WeekTiles(w: WeekStats) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val tiles = listOf(
        Triple(R.drawable.ic_schedule, w.averageMinutes?.let(::formatDuration) ?: "–", "im Schnitt gemessen"),
        Triple(R.drawable.ic_nights_stay, w.averageCalm?.let { "$it %" } ?: "–", "ruhig im Schnitt"),
        Triple(R.drawable.ic_alarm_on, w.averageWake?.let { clock(it) } ?: "–", "mittlere Weckzeit"),
        Triple(R.drawable.ic_calendar_month, w.wakeSpread?.let { "± $it min" } ?: "–", if ((w.wakeSpread ?: 99) <= 20) "sehr regelmäßig" else "Schwankung"),
    )
    tiles.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { (icon, value, label) -> Box(Modifier.weight(1f)) { StatTile(icon, value, label) } }
        }
    }
}

@Composable
fun StatTile(icon: Int, value: String, label: String) = PixCard(MaterialTheme.colorScheme.surfaceContainerHigh) {
    Badge(icon)
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NightRow(s: NightStats, onClick: () -> Unit) = PixCard(onClick = onClick) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Badge(s.mood?.let(::moodIcon) ?: R.drawable.ic_bedtime)
        Column(Modifier.weight(1f)) {
            Text(format(s.deadline, "EEEE, d. MMMM"), style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(formatDuration(s.minutes), s.calmPercent?.let { "$it % ruhig" }, s.mood?.let(::moodText)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
