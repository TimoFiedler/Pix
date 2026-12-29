package io.github.timofiedler.sleepalarm.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.Sensitivity
import io.github.timofiedler.sleepalarm.core.SleepPhases
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.design.CookieShape
import java.time.DayOfWeek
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
)

class PhoneActions(
    val change: ((AlarmConfig) -> AlarmConfig) -> Unit,
    val buzz: () -> Unit,
    val share: (NightLog) -> Unit,
    val copyCommand: () -> Unit,
    val connectHealth: () -> Unit = {},
    val openHealth: () -> Unit = {},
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
fun Page(title: String, padding: PaddingValues, content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    item { Text(title, Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.headlineLarge) }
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
    Page("Pix", padding) {
        item { HeroCard(ui, actions) { picking = true } }
        item {
            PixCard {
                Text(if (c.once) "Klingelt einmal" else "Klingelt ${daysText(c)}", style = MaterialTheme.typography.titleMedium)
                DayRow(c) { d -> actions.change { it.toggled(d) } }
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
        item { GoalCard(c, actions) }
    }
    if (picking) TimeDialog(c, { picking = false }) { h, m -> picking = false; actions.change { it.copy(hour = h, minute = m, enabled = true) } }
}

@Composable
private fun HeroCard(ui: UiState, actions: PhoneActions, pick: () -> Unit) {
    val c = ui.config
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
                            !c.enabled -> "Wecker aus"
                            ui.pending || ui.deadline <= System.currentTimeMillis() -> "Spätestens"
                            else -> "${formatDay(ui.deadline)}, spätestens"
                        }, color = on, style = MaterialTheme.typography.titleMedium,
                    )
                    PixSwitch(c.enabled, "Wecker") { v -> actions.change { it.copy(enabled = v) } }
                }
                Text(
                    "%02d:%02d".format(c.hour, c.minute),
                    Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Weckzeit ändern", role = Role.Button, onClick = pick),
                    color = on.copy(alpha = if (c.enabled) 1f else .6f), fontSize = 88.sp, lineHeight = 96.sp, fontWeight = FontWeight.Bold,
                )
                SyncLine(ui, on)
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

@Composable
private fun GoalCard(c: AlarmConfig, actions: PhoneActions) = PixCard {
    var goal by remember(c.goalMinutes) { mutableFloatStateOf(c.goalMinutes.toFloat()) }
    val h = LocalHapticFeedback.current
    val shown = goal.roundToInt()
    val bed = Math.floorMod(c.hour * 60 + c.minute - shown, 24 * 60)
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
private fun TimeDialog(c: AlarmConfig, cancel: () -> Unit, save: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(c.hour, c.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Spätestens wecken um") },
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
                SettingRow(R.drawable.ic_watch, if (ui.connectedOnce) "Uhr eingerichtet" else "Noch nicht verbunden",
                    if (ui.connectedOnce) "Einstellungen gelten, sobald die Uhr sie bestätigt." else "Öffne Pix einmal auf der Uhr. Beide Apps müssen dieselbe Version haben.")
                Button({ h.performHapticFeedback(HapticFeedbackType.Confirm); actions.buzz() }, Modifier.fillMaxWidth().height(56.dp)) {
                    Icon(painterResource(R.drawable.ic_vibration), null, Modifier.size(24.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("Uhr vibrieren lassen", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item {
            PixCard {
                SettingRow(R.drawable.ic_vibration, "Vibration", listOf("Langsam anschwellend", "Lang und deutlich", "Doppelschlag")[c.vibration.ordinal])
                Segments(listOf("Sanft", "Kräftig", "Herzschlag"), c.vibration.ordinal) { i -> actions.change { it.copy(vibration = VibrationStyle.entries[i]) } }
                SettingRow(R.drawable.ic_volume_up, "Ton", "Setzt nach 20 Sekunden ein") { PixSwitch(c.sound, "Ton") { v -> actions.change { it.copy(sound = v) } } }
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
                SettingRow(R.drawable.ic_error, "Weckanzeige öffnet sich nicht?", "Einmal am PC ausführen, während die Uhr per ADB verbunden ist.")
                FilledTonalButton(actions.copyCommand, Modifier.fillMaxWidth()) { Text("ADB-Befehl kopieren") }
            }
        }
        item { Text("Pix ${actions.version}. Kein Medizinprodukt. Deine Daten bleiben auf Uhr und Handy.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
    }
}
