package io.github.timofiedler.sleepalarm.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.AlarmTone
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.Sensitivity
import io.github.timofiedler.sleepalarm.core.SleepPhases
import io.github.timofiedler.sleepalarm.core.VibrationPattern
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.design.CookieShape
import io.github.timofiedler.sleepalarm.design.Labels
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

data class UiState(
    val config: AlarmConfig = AlarmConfig(),
    val connectedOnce: Boolean = false,
    val pending: Boolean = false,
    val deadline: Long = 0,
    /** Neueste zuerst, ohne Schnelltests. */
    val nights: List<NightLog> = emptyList(),
    val health: HealthState = HealthState.UNAVAILABLE,
    /** Schlafphasen der Health-App, nach Weckzeit der Nacht. */
    val phases: Map<Long, SleepPhases> = emptyMap(),
    /** Fehlende Freigaben auf der Uhr; null = noch nicht gemeldet. */
    val problems: List<String>? = null,
)

class PhoneActions(
    val change: ((AlarmConfig) -> AlarmConfig) -> Unit,
    val buzz: (String) -> Unit,
    val share: (NightLog) -> Unit,
    val copyCommand: () -> Unit,
    val connectHealth: () -> Unit = {},
    val openHealth: () -> Unit = {},
    val playTone: (AlarmTone) -> Unit = {},
    val reserve: (Long) -> Unit = {},
    val backup: () -> Unit = {},
    val restore: () -> Unit = {},
    val version: String = "",
)

private enum class Tab(val label: String, val icon: Int) {
    ALARM("Wecker", R.drawable.ic_alarm), SLEEP("Schlaf", R.drawable.ic_insights), WATCH("Uhr", R.drawable.ic_watch)
}

@Composable
fun PhoneApp(ui: UiState, actions: PhoneActions) {
    var tab by rememberSaveable { mutableStateOf(Tab.ALARM) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    val h = LocalHapticFeedback.current
    val night = ui.nights.firstOrNull { it.plan.deadline == open }
    BackHandler(night != null || tab != Tab.ALARM) { if (night != null) open = null else tab = Tab.ALARM }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab && night == null,
                        onClick = { h.performHapticFeedback(HapticFeedbackType.SegmentTick); open = null; tab = t },
                        icon = { Icon(painterResource(t.icon), null) }, label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        AnimatedContent(night?.plan?.deadline ?: tab, label = "Bereich") { target ->
            when (target) {
                Tab.ALARM -> AlarmTab(ui, actions, padding)
                Tab.SLEEP -> SleepTab(ui, actions, padding) { open = it }
                Tab.WATCH -> WatchTab(ui, actions, padding)
                else -> ui.nights.firstOrNull { it.plan.deadline == target }?.let { n -> NightScreen(n, ui.phases[n.plan.deadline], ui.config.sensitivity, padding, { open = null }, { actions.share(n) }) }
            }
        }
    }
}

// --- Bausteine ---

@Composable
fun Page(title: String, padding: PaddingValues, logo: Boolean = false, content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    item {
        Row(Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (logo) Logo()
            Text(title, style = MaterialTheme.typography.headlineLarge)
        }
    }
    content()
}

@Composable
fun PixCard(container: Color = MaterialTheme.colorScheme.surfaceContainer, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = container)
    val inner: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp), content = content)
    }
    if (onClick == null) Card(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, colors, content = inner)
    else Card(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = colors, content = inner)
}

/** App-Icon als Bildmarke in der Keksform. */
@Composable
private fun Logo() = Box(Modifier.size(48.dp).clip(CookieShape(9, .05f)).background(Brush.linearGradient(listOf(Color(0xFF4C5BC4), Color(0xFF1A1E4F)))), Alignment.Center) {
    // Vordergrund des Icons hat ringsum Rand für die Maske, daher größer zeichnen
    Image(painterResource(R.drawable.ic_launcher_fg), null, Modifier.requiredSize(78.dp))
}

/** Symbol in Keksform. */
@Composable
fun Badge(icon: Int, container: Color = MaterialTheme.colorScheme.secondaryContainer, content: Color = MaterialTheme.colorScheme.onSecondaryContainer) =
    Box(Modifier.size(44.dp).clip(CookieShape(8, .05f)).background(container), Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = content)
    }

@Composable
private fun SettingRow(icon: Int, title: String, subtitle: String? = null, trailing: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Badge(icon)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    trailing()
}

@Composable
private fun PixSwitch(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val h = LocalHapticFeedback.current
    Switch(
        checked, { h.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); onChange(it) },
        Modifier.semantics { contentDescription = label },
    )
}

@Composable
private fun Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val h = LocalHapticFeedback.current
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, label ->
            SegmentedButton(
                i == selected, { h.performHapticFeedback(HapticFeedbackType.SegmentTick); onSelect(i) },
                SegmentedButtonDefaults.itemShape(i, options.size), icon = {}, label = { Text(label, maxLines = 1) },
            )
        }
    }
}

// --- Wecker ---

@Composable
private fun AlarmTab(ui: UiState, actions: PhoneActions, padding: PaddingValues) {
    val c = ui.config
    var picking by rememberSaveable { mutableStateOf(false) }
    /** Tag, für den gerade eine eigene Zeit gewählt wird. */
    var pickingDay by rememberSaveable { mutableStateOf<DayOfWeek?>(null) }
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    // Bestätigt gilt die Angabe der Uhr: Nur sie weiß, ob der heutige Wecker schon erledigt ist.
    // Bis sie eine Änderung bestätigt, selbst rechnen.
    val next = ui.deadline.takeIf { ui.connectedOnce && !ui.pending && c.enabled && it > now } ?: Planner.nextDeadline(c, now, zone)
    val nextDay = next?.let { Instant.ofEpochMilli(it).atZone(zone).dayOfWeek } ?: Planner.nextDay(c, now, zone)
    val shownMinute = nextDay?.let(c::minuteOn) ?: (c.hour * 60 + c.minute)
    Page("Pix", padding, logo = true) {
        item { HeroCard(ui, next, shownMinute, actions) { picking = true } }
        item {
            PixCard {
                Text(if (c.once) "Klingelt einmal" else "Klingelt ${daysText(c)}", style = MaterialTheme.typography.titleMedium)
                DayRow(c) { d -> actions.change { it.toggled(d) } }
                if (!c.once) DayTimes(c, { pickingDay = it }) { d -> actions.change { it.withDayTime(d, null) } }
            }
        }
        item {
            PixCard {
                SettingRow(R.drawable.ic_wb_twilight, "Früh wecken", if (c.windowMinutes == 0) "Nur zur eingestellten Zeit" else "Bei leichtem Schlaf bis ${c.windowMinutes} min vorher")
                Segments(AlarmConfig.WINDOWS.map { if (it == 0) "Aus" else "$it" }, AlarmConfig.WINDOWS.indexOf(c.windowMinutes)) { i ->
                    actions.change { it.copy(windowMinutes = AlarmConfig.WINDOWS[i]) }
                }
            }
        }
        item { GoalCard(c, shownMinute, actions) }
        // Die Uhr-App kennt nur Stunde und Minute und nimmt den nächsten Zeitpunkt: weiter weg wäre es der falsche Tag.
        if (next != null && next + 5 * 60_000 < now + 24 * 3_600_000L) item {
            PixCard {
                SettingRow(R.drawable.ic_phone_android, "Reserve am Handy", "Stellt in der Uhr-App deines Handys einen Wecker für ${format(next + 5 * 60_000, "HH:mm")}.")
                FilledTonalButton({ actions.reserve(next) }, Modifier.fillMaxWidth()) { Text("Reservewecker stellen") }
            }
        }
    }
    if (picking) {
        val own = nextDay?.takeIf { !c.once && it.value - 1 in c.dayTimes }
        TimeDialog(if (own == null) "Spätestens wecken um" else "${LONG[own.ordinal]} spätestens um", own?.let(c::minuteOn) ?: (c.hour * 60 + c.minute), { picking = false }) { h, m ->
            picking = false; actions.change { it.withTime(own, h, m) }
        }
    }
    pickingDay?.let { d ->
        TimeDialog("${LONG[d.ordinal]} spätestens um", c.minuteOn(d), { pickingDay = null }) { h, m -> pickingDay = null; actions.change { it.withDayTime(d, h * 60 + m) } }
    }
}

@Composable
private fun HeroCard(ui: UiState, next: Long?, shownMinute: Int, actions: PhoneActions, pick: () -> Unit) {
    val c = ui.config
    val now = System.currentTimeMillis()
    val skipped = c.skipAt.takeIf { it > now && c.enabled }
    val cs = MaterialTheme.colorScheme
    val on = if (c.enabled) cs.onPrimaryContainer else cs.onSurfaceVariant
    Card(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, CardDefaults.cardColors(if (c.enabled) cs.primaryContainer else cs.surfaceContainerHigh)) {
        Box {
            // Große Form im Hintergrund, vom Kartenrand angeschnitten
            Box(Modifier.align(Alignment.TopEnd).offset(56.dp, (-48).dp).size(220.dp).clip(CookieShape(9, .06f)).background(on.copy(alpha = .08f)))
            Column(Modifier.padding(24.dp), Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(
                        when {
                            next == null -> "Wecker aus"
                            else -> "${formatDay(next)}, spätestens"
                        }, color = on, style = MaterialTheme.typography.titleMedium,
                    )
                    PixSwitch(c.enabled, "Wecker") { v -> actions.change { it.copy(enabled = v) } }
                }
                Text(
                    next?.let { format(it, "HH:mm") } ?: clock(shownMinute),
                    Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Weckzeit ändern", role = Role.Button, onClick = pick),
                    color = on.copy(alpha = if (c.enabled) 1f else .6f), fontSize = 88.sp, lineHeight = 96.sp, fontWeight = FontWeight.Bold,
                )
                SyncLine(ui, on)
                if (skipped != null) TextButton({ actions.change { it.copy(skipAt = 0) } }, contentPadding = PaddingValues(0.dp)) {
                    Text("${format(skipped, "EEE HH:mm")} fällt aus. Doch wecken", color = on)
                } else if (next != null && !c.once) TextButton({ actions.change { it.copy(skipAt = next) } }, contentPadding = PaddingValues(0.dp)) {
                    Icon(painterResource(R.drawable.ic_event_busy), null, Modifier.size(20.dp), tint = on)
                    Text("  Diesen Wecker überspringen", color = on)
                }
            }
        }
    }
}

/** Sagt ehrlich, ob die Uhr die Einstellung schon übernommen hat. */
@Composable
private fun SyncLine(ui: UiState, color: Color) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    val (icon, text) = when {
        !ui.connectedOnce -> R.drawable.ic_watch to "Noch keine Verbindung zur Uhr"
        ui.pending -> R.drawable.ic_error to "Noch nicht auf der Uhr. Dort gilt weiter: " +
            if (ui.deadline > System.currentTimeMillis()) format(ui.deadline, "EEE HH:mm") else "kein Wecker"
        else -> R.drawable.ic_check_circle to "Von der Uhr bestätigt"
    }
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color)
    Text(text, color = color, style = MaterialTheme.typography.labelLarge)
}

private val SHORT = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
private val LONG = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")

fun daysText(c: AlarmConfig): String = when {
    c.once -> "einmal"
    c.days == AlarmConfig.ALL_DAYS -> "täglich"
    c.days == AlarmConfig.WORKDAYS -> "Mo bis Fr"
    else -> DayOfWeek.entries.filter(c::ringsOn).joinToString(", ") { SHORT[it.ordinal] }
}

@Composable
private fun DayRow(c: AlarmConfig, toggle: (DayOfWeek) -> Unit) {
    val h = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEach { d ->
            val on = !c.once && c.ringsOn(d)
            Box(
                Modifier.weight(1f).aspectRatio(1f).clip(if (on) CookieShape(8, .05f) else CircleShape)
                    .background(if (on) cs.primary else cs.surfaceContainerHighest)
                    .clickable(role = Role.Checkbox) { h.performHapticFeedback(HapticFeedbackType.SegmentTick); toggle(d) }
                    .semantics { contentDescription = LONG[d.ordinal]; selected = on },
                Alignment.Center,
            ) { Text(SHORT[d.ordinal], color = if (on) cs.onPrimary else cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Eigene Weckzeiten je Wochentag, eingeklappt bis man sie braucht. */
@Composable
private fun DayTimes(c: AlarmConfig, pick: (DayOfWeek) -> Unit, reset: (DayOfWeek) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val own = c.dayTimes.count { (d, _) -> c.ringsOn(DayOfWeek.of(d + 1)) }
    Expander("Eigene Zeiten je Tag", if (own == 0) "z. B. am Wochenende später" else if (own == 1) "1 Tag" else "$own Tage", open) { open = !open }
    AnimatedVisibility(open) {
        Column {
            DayOfWeek.entries.filter(c::ringsOn).forEach { d ->
                val has = d.value - 1 in c.dayTimes
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(LONG[d.ordinal], Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (has) TextButton({ reset(d) }) { Text("Zurücksetzen") }
                    TextButton({ pick(d) }) {
                        Text(clock(c.minuteOn(d)), style = MaterialTheme.typography.titleMedium, color = if (has) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Zeile, die einen Bereich auf- und zuklappt. */
@Composable
private fun Expander(title: String, value: String, open: Boolean, toggle: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = if (open) "Einklappen" else "Ausklappen", role = Role.Button, onClick = toggle).padding(vertical = 8.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(painterResource(R.drawable.ic_keyboard_arrow_down), null, Modifier.size(28.dp).rotate(if (open) 180f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Auswählbare Zeile mit Platz für ein kleines Bild rechts. */
@Composable
private fun ChoiceRow(label: Pair<String, String>, selected: Boolean, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (selected) cs.primaryContainer else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label.first, style = MaterialTheme.typography.titleMedium, color = if (selected) cs.onPrimaryContainer else cs.onSurface)
            Text(label.second, style = MaterialTheme.typography.bodySmall, color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant)
        }
        trailing()
    }
}

/** Vibrationsmuster als kleine Balken: Höhe = Stärke. */
@Composable
private fun PatternShape(v: VibrationStyle, color: Color) {
    val shape = remember(v) { VibrationPattern.of(v, 1f).shape(26) }
    Row(Modifier.width(92.dp).height(26.dp), Arrangement.spacedBy(1.dp), Alignment.CenterVertically) {
        shape.forEach { a -> Box(Modifier.weight(1f).fillMaxHeight(maxOf(.08f, a)).clip(CircleShape).background(color.copy(alpha = if (a > 0) 1f else .35f))) }
    }
}

@Composable
private fun GoalCard(c: AlarmConfig, wake: Int, actions: PhoneActions) = PixCard {
    var goal by remember(c.goalMinutes) { mutableFloatStateOf(c.goalMinutes.toFloat()) }
    val h = LocalHapticFeedback.current
    val shown = goal.roundToInt()
    val bed = Math.floorMod(wake - shown, 24 * 60)
    SettingRow(R.drawable.ic_bedtime, "Ins Bett um ${clock(bed)}", "für ${formatDuration(shown)} Schlaf")
    Slider(
        goal, { v -> if (v != goal) { h.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); goal = v } },
        valueRange = AlarmConfig.GOALS.first.toFloat()..AlarmConfig.GOALS.last.toFloat(),
        steps = (AlarmConfig.GOALS.last - AlarmConfig.GOALS.first) / AlarmConfig.GOAL_STEP - 1,
        onValueChangeFinished = { val g = goal.roundToInt(); if (g != c.goalMinutes) actions.change { it.copy(goalMinutes = g) } },
        modifier = Modifier.semantics { contentDescription = "Schlafziel" },
    )
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Uhr erinnert an die Schlafenszeit", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        PixSwitch(c.bedtimeReminder, "Schlafenszeit-Erinnerung") { v -> actions.change { it.copy(bedtimeReminder = v) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, minuteOfDay: Int, cancel: () -> Unit, save: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(minuteOfDay / 60, minuteOfDay % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        confirmButton = { Button({ save(state.hour, state.minute) }) { Text("Speichern") } },
        dismissButton = { TextButton(cancel) { Text("Abbrechen") } },
        text = { Box(Modifier.fillMaxWidth(), Alignment.Center) { TimePicker(state) } },
    )
}

// --- Uhr ---

@Composable
private fun WatchTab(ui: UiState, actions: PhoneActions, padding: PaddingValues) {
    val c = ui.config
    val cs = MaterialTheme.colorScheme
    val h = LocalHapticFeedback.current
    Page("Uhr", padding) {
        item {
            PixCard(cs.secondaryContainer) {
                SettingRow(R.drawable.ic_watch, if (ui.connectedOnce) "Pixel Watch" else "Noch nicht verbunden",
                    if (ui.connectedOnce) "Einstellungen gelten, sobald die Uhr sie bestätigt." else "Öffne Pix einmal auf der Uhr. Beide Apps müssen dieselbe Version haben.")
                Button({ h.performHapticFeedback(HapticFeedbackType.Confirm); actions.buzz("") }, Modifier.fillMaxWidth().height(56.dp)) {
                    Icon(painterResource(R.drawable.ic_vibration), null, Modifier.size(24.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("Uhr vibrieren lassen", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (ui.connectedOnce) item { SetupCard(ui, actions) }
        item { VibrationCard(c, actions) }
        item { ToneCard(c, actions) }
        item {
            PixCard {
                SettingRow(R.drawable.ic_snooze, "Schlummern", "So lange ist nach dem Antippen Ruhe")
                Segments(AlarmConfig.SNOOZES.map { "$it min" }, AlarmConfig.SNOOZES.indexOf(c.snoozeMinutes)) { i -> actions.change { it.copy(snoozeMinutes = AlarmConfig.SNOOZES[i]) } }
            }
        }
        item {
            PixCard {
                SettingRow(R.drawable.ic_motion_sensor_active, "Empfindlichkeit", "Wie wenig Bewegung zum frühen Wecken reicht")
                Segments(listOf("Niedrig", "Mittel", "Hoch"), c.sensitivity.ordinal) { i -> actions.change { it.copy(sensitivity = Sensitivity.entries[i]) } }
                SettingRow(R.drawable.ic_ecg_heart, "Puls messen", "Erkennt leichten Schlaf besser. Auf der Uhr erlauben, braucht etwas Akku.") { PixSwitch(c.heartRate, "Puls messen") { v -> actions.change { it.copy(heartRate = v) } } }
            }
        }
        item {
            PixCard {
                SettingRow(R.drawable.ic_backup, "Daten sichern", "Alle Nächte und Vorlieben in einer Datei. Beim Wiederherstellen bleibt deine Weckzeit, wie sie ist.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(actions.backup, Modifier.weight(1f)) { Text("Sichern") }
                    OutlinedButton(actions.restore, Modifier.weight(1f)) { Text("Wiederherstellen") }
                }
            }
        }
        item { Text("Pix ${actions.version}. Kein Medizinprodukt. Deine Daten bleiben auf Uhr und Handy.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
    }
}

/** Was der Uhr noch fehlt, damit alles klappt. */
@Composable
private fun SetupCard(ui: UiState, actions: PhoneActions) {
    val p = ui.problems
    PixCard {
        Text("Einrichtung", style = MaterialTheme.typography.titleLarge)
        if (p == null) {
            Text("Öffne Pix einmal auf der Uhr, dann steht hier, ob alles bereit ist.", style = MaterialTheme.typography.bodyMedium)
            return@PixCard
        }
        fun missing(vararg names: String) = names.any { it in p }
        Check("Benachrichtigungen", !missing("NOTIFICATIONS", "FULL_SCREEN", "EXACT"), "Auf der Uhr in Pix antippen")
        Check("Weckanzeige öffnet sich von selbst", !missing("OVERLAY"), "Einmal per ADB freigeben")
        if (missing("OVERLAY")) FilledTonalButton(actions.copyCommand, Modifier.fillMaxWidth()) { Text("ADB-Befehl kopieren") }
        if (ui.config.heartRate) Check("Puls, auch nachts", !missing("PULSE", "PULSE_BACKGROUND"), "Auf der Uhr „Immer zulassen\" wählen")
        else Check("Puls", false, "Unten einschalten, erkennt leichten Schlaf besser")
        if (ui.health != HealthState.UNAVAILABLE) Check("Schlafphasen", ui.health == HealthState.ALLOWED, "Unter „Schlaf\" verbinden")
    }
}

@Composable
private fun Check(title: String, ok: Boolean, hint: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    val cs = MaterialTheme.colorScheme
    Icon(painterResource(if (ok) R.drawable.ic_check_circle else R.drawable.ic_error), if (ok) "erledigt" else "offen", Modifier.size(24.dp), tint = if (ok) cs.primary else cs.tertiary)
    Column {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (!ok) Text(hint, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

/** Auswählen lässt die Uhr das Muster gleich vorführen. */
@Composable
private fun VibrationCard(c: AlarmConfig, actions: PhoneActions) = PixCard {
    var open by rememberSaveable { mutableStateOf(false) }
    val h = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(R.drawable.ic_vibration)
        Expander("Vibration", Labels.of(c.vibration).first, open) { open = !open }
    }
    AnimatedVisibility(open) {
        Column {
            Text("Antippen spielt das Muster auf der Uhr.", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VibrationStyle.entries.forEach { v ->
                ChoiceRow(Labels.of(v), v == c.vibration, {
                    h.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (v != c.vibration) actions.change { it.copy(vibration = v) }
                    actions.buzz("v:${v.name}")
                }) { PatternShape(v, MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

@Composable
private fun ToneCard(c: AlarmConfig, actions: PhoneActions) = PixCard {
    var open by rememberSaveable { mutableStateOf(false) }
    val h = LocalHapticFeedback.current
    SettingRow(R.drawable.ic_volume_up, "Ton", if (c.sound) "Zusätzlich zur Vibration" else "Aus, nur Vibration") { PixSwitch(c.sound, "Ton") { v -> actions.change { it.copy(sound = v) } } }
    if (!c.sound) return@PixCard
    Expander("Weckton", Labels.of(c.tone).first, open) { open = !open }
    AnimatedVisibility(open) {
        Column {
            Text("Antippen spielt den Ton am Handy, das Uhrsymbol auf der Uhr.", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AlarmTone.entries.forEach { t ->
                ChoiceRow(Labels.of(t), t == c.tone, {
                    h.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (t != c.tone) actions.change { it.copy(tone = t) }
                    actions.playTone(t)
                }) {
                    IconButton({ actions.buzz("t:${t.name}") }) { Icon(painterResource(R.drawable.ic_watch), "${Labels.of(t).first} auf der Uhr anhören") }
                }
            }
        }
    }
    Text("Setzt ein", style = MaterialTheme.typography.titleMedium)
    Segments(AlarmConfig.TONE_DELAYS.map { if (it == 0) "sofort" else "$it s" }, AlarmConfig.TONE_DELAYS.indexOf(c.toneDelay)) { i -> actions.change { it.copy(toneDelay = AlarmConfig.TONE_DELAYS[i]) } }
    val auto = c.volume == 0
    var volume by remember(c.volume) { mutableFloatStateOf(if (auto) AlarmConfig.MIN_VOLUME.toFloat() else c.volume.toFloat()) }
    var touched by remember(c.volume) { mutableStateOf(false) }
    Text(if (auto && !touched) "Lautstärke wie an der Uhr, mindestens ${AlarmConfig.MIN_VOLUME} %" else "Lautstärke ${volume.roundToInt()} %", style = MaterialTheme.typography.titleMedium)
    Slider(volume, { volume = it; touched = true }, Modifier.semantics { contentDescription = "Lautstärke" }, valueRange = 10f..100f, steps = 17,
        onValueChangeFinished = { val v = volume.roundToInt(); if (v != c.volume) actions.change { it.copy(volume = v) } })
}
