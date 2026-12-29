package io.github.timofiedler.sleepalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.AlarmState
import io.github.timofiedler.sleepalarm.core.NightStats
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.Rest
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.core.WindowCheck
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.delay

data class UiState(
    val config: AlarmConfig = AlarmConfig(),
    val state: AlarmState = AlarmState(),
    val schedule: Schedule = Schedule(),
    val problems: List<Problem> = emptyList(),
    val lastNight: NightStats? = null,
    val lastWindow: WindowCheck? = null,
)

/** Eine Auswahlliste: Titel, Möglichkeiten, aktueller Index und Übernahme. */
private class Choice(val title: String, val options: List<Pair<String, String?>>, val selected: Int, val pick: (Int) -> Unit)

private val SENSITIVITY = listOf("Niedrig" to "nur bei deutlicher Bewegung", "Mittel" to "für die meisten passend", "Hoch" to "schon bei kleiner Bewegung")
private val VIBRATION = listOf("Sanft" to "langsam anschwellend", "Kräftig" to "lang und deutlich", "Herzschlag" to "Doppelschlag")

@Composable
fun MainApp(ui: UiState, actions: UiActions) = PixTheme {
    val nav = rememberSwipeDismissableNavController()
    val c = ui.config
    AppScaffold {
        SwipeDismissableNavHost(nav, startDestination = "main") {
            composable("main") { MainScreen(ui, actions) { nav.navigate(it) } }
            composable("time") {
                val h = LocalHapticFeedback.current
                ScreenScaffold(timeText = {}) { // Platz für den Zeitwähler
                    TimePicker(LocalTime.of(c.hour, c.minute), { t ->
                        h.performHapticFeedback(HapticFeedbackType.Confirm)
                        actions.change { it.copy(hour = t.hour, minute = t.minute, enabled = true) }
                        nav.popBackStack()
                    }, timePickerType = androidx.wear.compose.material3.TimePickerType.HoursMinutes24H)
                }
            }
            composable("settings") { SettingsScreen(c, actions) { nav.navigate(it) } }
            composable("days") { DaysScreen(c, actions) }
            composable("night") { ui.lastNight?.let { NightScreen(it, ui.lastWindow) } }
            composable("window") {
                ChoiceScreen(Choice("Früh wecken", AlarmConfig.WINDOWS.map { (if (it == 0) "Aus" else "$it min vorher") to null },
                    AlarmConfig.WINDOWS.indexOf(c.windowMinutes)) { i -> actions.change { it.copy(windowMinutes = AlarmConfig.WINDOWS[i]) } })
            }
            composable("sensitivity") {
                ChoiceScreen(Choice("Empfindlichkeit", SENSITIVITY, c.sensitivity.ordinal) { i ->
                    actions.change { it.copy(sensitivity = io.github.timofiedler.sleepalarm.core.Sensitivity.entries[i]) }
                })
            }
            composable("vibration") {
                ChoiceScreen(Choice("Vibration", VIBRATION, c.vibration.ordinal) { i ->
                    val style = VibrationStyle.entries[i]
                    actions.change { it.copy(vibration = style) }
                    actions.previewVibration(style)
                })
            }
            composable("goal") {
                val goals = (AlarmConfig.GOALS step 30).toList()
                ChoiceScreen(Choice("Schlafziel", goals.map { formatDuration(it) to null }, goals.indexOf(c.goalMinutes)) { i ->
                    actions.change { it.copy(goalMinutes = goals[i]) }
                })
            }
        }
    }
}

// --- Bausteine ---

@Composable
private fun PixList(content: TransformingLazyColumnScope.(TransformationSpec) -> Unit) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    ScreenScaffold(state) { padding ->
        TransformingLazyColumn(Modifier.fillMaxSize(), state, padding) { content(spec) }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.Entry(
    spec: TransformationSpec, icon: Int, title: String, subtitle: String? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainer, content: Color = MaterialTheme.colorScheme.onSurface,
    accent: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit,
) = Button(
    onClick = haptic(action = onClick),
    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
    colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content, secondaryContentColor = content.copy(alpha = .8f), iconColor = accent),
    transformation = SurfaceTransformation(spec),
    icon = { Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.IconSize)) },
    secondaryLabel = subtitle?.let { { Text(it, maxLines = 2) } },
    label = { Text(title, maxLines = 2) },
)

@Composable
private fun TransformingLazyColumnItemScope.Toggle(
    spec: TransformationSpec, icon: Int?, title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit,
) {
    val h = LocalHapticFeedback.current
    SwitchButton(
        checked, { h.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); onChange(it) },
        Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
        icon = icon?.let { { Icon(painterResource(it), null, Modifier.size(ButtonDefaults.IconSize)) } },
        secondaryLabel = subtitle?.let { { Text(it, maxLines = 2) } },
        label = { Text(title, maxLines = 2) },
    )
}

@Composable
private fun TransformingLazyColumnItemScope.Heading(spec: TransformationSpec, text: String) = ListHeader(
    Modifier.fillMaxWidth().transformedHeight(this, spec), transformation = SurfaceTransformation(spec),
) { Text(text) }

@Composable
private fun ChoiceScreen(choice: Choice) = PixList { spec ->
    item { Heading(spec, choice.title) }
    items(choice.options.size) { i ->
        val h = LocalHapticFeedback.current
        val (label, hint) = choice.options[i]
        RadioButton(
            selected = i == choice.selected,
            onSelect = { h.performHapticFeedback(HapticFeedbackType.SegmentTick); choice.pick(i) },
            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
            transformation = SurfaceTransformation(spec),
            secondaryLabel = hint?.let { { Text(it, maxLines = 2) } },
            label = { Text(label) },
        )
    }
}

// --- Bildschirme ---

@Composable
private fun MainScreen(ui: UiState, actions: UiActions, go: (String) -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val c = ui.config
    val s = ui.schedule
    val colors = MaterialTheme.colorScheme
    PixList { spec ->
        item { Hero(ui, now) { go("time") } }
        items(ui.problems.size) { i ->
            val p = ui.problems[i]
            Entry(spec, R.drawable.ic_error, p.text, p.hint, colors.tertiaryContainer, colors.onTertiaryContainer, colors.onTertiaryContainer) { actions.fix(p) }
        }
        val test = ui.state.test
        if (test != null) item {
            Entry(spec, R.drawable.ic_science, "Test läuft", "klingelt in ${((test.deadline - now) / 1000).coerceAtLeast(0)} s, tippen zum Abbrechen",
                colors.tertiary, colors.onTertiary, colors.onTertiary, actions.cancelTest)
        } else if (ui.state.nightForDeadline != 0L && ui.state.nightForDeadline == s.deadline || Planner.nightPossible(s, now)) item {
            val left = formatDuration(((s.deadline!! - now) / 60_000).toInt())
            when {
                ui.state.nightForDeadline == s.deadline -> Entry(spec, R.drawable.ic_nights_stay, "Schlaf gut", "Messung läuft, tippen zum Beenden",
                    colors.primaryContainer, colors.onPrimaryContainer, colors.onPrimaryContainer, actions.stopNight)
                else -> Entry(spec, R.drawable.ic_bedtime, "Gute Nacht", "noch $left",
                    colors.primary, colors.onPrimary, colors.onPrimary, actions.startNight)
            }
        }
        item { Toggle(spec, R.drawable.ic_alarm, "Wecker", c.enabled, daysText(c)) { on -> actions.change { it.copy(enabled = on) } } }
        if (!c.heartRate && c.windowMinutes > 0) item {
            Entry(spec, R.drawable.ic_ecg_heart, "Puls nutzen", "erkennt leichten Schlaf besser") { actions.change { it.copy(heartRate = true) } }
        }
        ui.lastNight?.let { n ->
            item { Entry(spec, R.drawable.ic_insights, "Letzte Nacht", nightLine(n)) { go("night") } }
        }
        item { Entry(spec, R.drawable.ic_tune, "Einstellungen") { go("settings") } }
        item {
            Text("Pix ${actions.version}", Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

/** Große Weckzeit; antippen stellt sie. */
@Composable
private fun Hero(ui: UiState, now: Long, onClick: () -> Unit) {
    val s = ui.schedule
    val next = s.snooze ?: s.deadline
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClickLabel = "Weckzeit ändern", onClick = haptic(action = onClick))
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                ui.state.phase == Phase.SNOOZED -> "Schlummert bis"
                next == null -> "Wecker aus"
                else -> "Spätestens ${formatDay(next, now)}"
            },
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
        )
        Text(
            next?.let(::formatTime) ?: "%02d:%02d".format(ui.config.hour, ui.config.minute),
            fontSize = 50.sp, fontWeight = FontWeight.Bold, lineHeight = 54.sp,
            color = if (next == null) colors.outline else colors.primary,
        )
        val hint = when {
            next == null -> "Tippen zum Stellen"
            s.snooze != null -> null
            ui.config.windowMinutes > 0 -> "früh ab ${formatTime(next - ui.config.windowMinutes * 60_000L)}"
            else -> "ohne frühes Wecken"
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun SettingsScreen(c: AlarmConfig, actions: UiActions, go: (String) -> Unit) = PixList { spec ->
    item { Heading(spec, "Wecken") }
    item { Entry(spec, R.drawable.ic_calendar_month, "Tage", daysText(c)) { go("days") } }
    item { Entry(spec, R.drawable.ic_wb_twilight, "Früh wecken", if (c.windowMinutes == 0) "aus" else "bis ${c.windowMinutes} min vorher") { go("window") } }
    if (c.windowMinutes > 0) item {
        Entry(spec, R.drawable.ic_motion_sensor_active, "Empfindlichkeit", SENSITIVITY[c.sensitivity.ordinal].first.lowercase()) { go("sensitivity") }
    }
    item { Heading(spec, "Klingeln") }
    item { Entry(spec, R.drawable.ic_vibration, "Vibration", VIBRATION[c.vibration.ordinal].first.lowercase()) { go("vibration") } }
    item { Toggle(spec, R.drawable.ic_volume_up, "Ton", c.sound, "nach 20 Sekunden") { on -> actions.change { it.copy(sound = on) } } }
    item { Heading(spec, "Schlaf") }
    item { Entry(spec, R.drawable.ic_bedtime, "Schlafziel", formatDuration(c.goalMinutes)) { go("goal") } }
    item { Toggle(spec, R.drawable.ic_schedule, "Schlafenszeit", c.bedtimeReminder, "erinnern") { on -> actions.change { it.copy(bedtimeReminder = on) } } }
    item { Toggle(spec, R.drawable.ic_ecg_heart, "Puls messen", c.heartRate, "braucht etwas Akku") { on -> actions.change { it.copy(heartRate = on) } } }
    item { Heading(spec, "Prüfen") }
    item { Entry(spec, R.drawable.ic_science, "Schnelltest", "3 min, Bewegung weckt nach 1 min", onClick = actions.startTest) }
}

private val DAY_SHORT = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
private val DAY_LONG = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")

fun daysText(c: AlarmConfig): String = when {
    c.once -> "einmalig"
    c.days == AlarmConfig.ALL_DAYS -> "täglich"
    c.days == AlarmConfig.WORKDAYS -> "Mo bis Fr"
    else -> DayOfWeek.entries.filter(c::ringsOn).joinToString(" ") { DAY_SHORT[it.ordinal] }
}

@Composable
private fun DaysScreen(c: AlarmConfig, actions: UiActions) = PixList { spec ->
    item { Heading(spec, if (c.once) "Klingelt einmal" else "Klingelt ${daysText(c)}") }
    items(7) { i ->
        val day = DayOfWeek.entries[i]
        Toggle(spec, null, DAY_LONG[i], !c.once && c.ringsOn(day)) { actions.change { it.toggled(day) } }
    }
}

fun windowText(w: WindowCheck): String = when (w.result) {
    WindowCheck.Result.EARLY -> "früh geweckt"
    WindowCheck.Result.OFF -> "Früh wecken war aus"
    WindowCheck.Result.NO_DATA -> "Messwerte fehlten (${w.coverage} %)"
    WindowCheck.Result.BATTERY -> "Akku war fast leer"
    WindowCheck.Result.STILL -> "Du lagst im Weckfenster ruhig"
    WindowCheck.Result.MISSED -> "${if (w.byPulse) "Puls" else "Bewegung"} um ${formatTime(w.wouldWake!!)} reichte nicht"
}

fun nightLine(n: NightStats): String =
    listOfNotNull(formatDuration(n.minutes), n.calmPercent?.let { "$it % ruhig" }).joinToString(" · ")

@Composable
private fun NightScreen(n: NightStats, w: WindowCheck?) = PixList { spec ->
    item { Heading(spec, "Letzte Nacht") }
    item { RestStrip(n, Modifier.fillMaxWidth().padding(horizontal = 10.dp)) }
    val facts = buildList {
        add(Triple(R.drawable.ic_schedule, formatDuration(n.minutes), "gemessen ab ${formatTime(n.start)}"))
        n.calmPercent?.let { add(Triple(R.drawable.ic_nights_stay, "$it %", "ruhige Zeit")) }
        add(Triple(R.drawable.ic_directions_run, "${n.moves}", "Bewegungen"))
        n.pulseAverage?.let { add(Triple(R.drawable.ic_ecg_heart, "$it", "Puls, tiefster ${n.pulseLowest}")) }
        n.wokenAt?.let { add(Triple(R.drawable.ic_alarm_on, formatTime(it), if (n.minutesEarly > 0) "${n.minutesEarly} min früher geweckt" else "zur Weckzeit geweckt")) }
    }
    items(facts.size) { i -> Fact(facts[i]) }
    if (w != null && w.result != WindowCheck.Result.EARLY) item { Fact(Triple(R.drawable.ic_wb_twilight, "Warum nicht früher?", windowText(w))) }
}

@Composable
private fun Fact(f: Triple<Int, String, String>) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(f.first), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
    Column {
        Text(f.second, style = MaterialTheme.typography.titleMedium)
        Text(f.third, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Verlauf der Nacht: Höhe und Farbe zeigen ruhig, leicht bewegt oder unruhig. */
@Composable
private fun RestStrip(n: NightStats, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(40.dp), Arrangement.spacedBy(1.dp), Alignment.Bottom) {
            n.blocks.forEach { b ->
                val (h, color) = when (b.rest) {
                    Rest.CALM -> .35f to c.primaryDim
                    Rest.LIGHT -> .65f to c.primary
                    Rest.RESTLESS -> 1f to c.tertiary
                }
                Box(Modifier.weight((b.end - b.start).toFloat()).fillMaxHeight(h).clip(RoundedCornerShape(4.dp)).background(color))
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(formatTime(n.start), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Text(formatTime(n.end), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
        Text("hohe Balken = unruhig", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
    }
}
