package io.github.timofiedler.sleepalarm.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Picker
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.rememberPickerState
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.AlarmState
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.core.Sensitivity
import java.time.DayOfWeek
import kotlinx.coroutines.delay

data class UiState(
    val config: AlarmConfig = AlarmConfig(),
    val state: AlarmState = AlarmState(),
    val schedule: Schedule = Schedule(),
    val problems: List<Problem> = emptyList(),
) {
    val testRunning: Boolean get() = state.test != null
}

private enum class Screen { MAIN, TIME, DAYS }

@Composable
fun MainApp(ui: UiState, actions: UiActions) {
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    MaterialTheme {
        BackHandler(enabled = screen != Screen.MAIN) { screen = Screen.MAIN }
        when (screen) {
            Screen.MAIN -> MainScreen(ui, actions, { screen = Screen.TIME }, { screen = Screen.DAYS })
            Screen.TIME -> TimeScreen(ui.config) { h, m ->
                actions.change { it.copy(hour = h, minute = m, enabled = true) }
                screen = Screen.MAIN
            }
            Screen.DAYS -> DaysScreen(ui.config, actions)
        }
    }
}

@Composable
fun ListScreen(content: ScalingLazyListScope.() -> Unit) {
    val list = rememberScalingLazyListState(initialCenterItemIndex = 0)
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(list) }) {
        ScalingLazyColumn(Modifier.fillMaxSize(), list, content = content, horizontalAlignment = Alignment.CenterHorizontally)
    }
}

@Composable
fun Action(title: String, subtitle: String? = null, color: Color = Color(0xFF26282E), onClick: () -> Unit) = Chip(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth(),
    colors = ChipDefaults.chipColors(backgroundColor = color, contentColor = Color.White),
    label = { Text(title, maxLines = 2) },
    secondaryLabel = subtitle?.let { { Text(it, maxLines = 2) } },
)

@Composable
private fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) = ToggleChip(
    checked = checked, onCheckedChange = onChange, modifier = Modifier.fillMaxWidth(),
    colors = ToggleChipDefaults.toggleChipColors(), label = { Text(title, maxLines = 2) },
    toggleControl = { Switch(checked) },
)

@Composable
private fun MainScreen(ui: UiState, actions: UiActions, openTime: () -> Unit, openDays: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val c = ui.config
    ListScreen {
        item { Header(ui, now) }
        items(ui.problems.size) { i -> Action(ui.problems[i].text, "Antippen zum Beheben", Color(0xFF6B4A12)) { actions.fix(ui.problems[i]) } }
        item { Toggle("Wecker", c.enabled) { on -> actions.change { it.copy(enabled = on) } } }
        if (ui.schedule.deadline != null && !ui.testRunning) item {
            val manual = ui.state.nightForDeadline == ui.schedule.deadline
            when {
                manual -> Action("Messung beenden", "Schlaf wird gemessen", Color(0xFF1E5236), actions.stopNight)
                ui.schedule.track == null -> Action("Gute Nacht", "Messung jetzt starten", Color(0xFF1E5236), actions.startNight)
            }
        }
        item { Action("Weckzeit", "spätestens %02d:%02d".format(c.hour, c.minute), Night, openTime) }
        item { Action("Tage", daysText(c), onClick = openDays) }
        item {
            val i = AlarmConfig.WINDOWS.indexOf(c.windowMinutes)
            Action("Früh wecken", if (c.windowMinutes == 0) "aus" else "bis ${c.windowMinutes} min vorher") {
                actions.change { it.copy(windowMinutes = AlarmConfig.WINDOWS[(i + 1) % AlarmConfig.WINDOWS.size]) }
            }
        }
        if (c.windowMinutes > 0) item {
            Action("Empfindlichkeit", listOf("niedrig", "mittel", "hoch")[c.sensitivity.ordinal]) {
                actions.change { it.copy(sensitivity = Sensitivity.entries[(it.sensitivity.ordinal + 1) % 3]) }
            }
        }
        if (c.windowMinutes > 0) item { Toggle("Puls messen", c.heartRate) { on -> actions.change { it.copy(heartRate = on) } } }
        item { Toggle("Ton nach 20 s", c.sound) { on -> actions.change { it.copy(sound = on) } } }
        item {
            val test = ui.state.test
            if (test == null) Action("Schnelltest", "3 min, Bewegung weckt nach 1 min") { actions.startTest() }
            else Action("Test abbrechen", "klingelt in ${((test.deadline - now) / 1000).coerceAtLeast(0)} s", Color(0xFF6B4A12)) { actions.cancelTest() }
        }
    }
}

@Composable
private fun Header(ui: UiState, now: Long) {
    val next = ui.schedule.snooze ?: ui.schedule.deadline
    Column(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when {
                ui.state.phase == Phase.SNOOZED -> "Schlummert bis"
                next == null -> "Kein Wecker aktiv"
                else -> "Weckt spätestens"
            },
            fontSize = 13.sp, color = Accent,
        )
        Text(next?.let(::formatDayTime) ?: "--:--", fontSize = 30.sp, fontWeight = FontWeight.Medium)
        if (next != null) Text(formatRemaining(next - now), fontSize = 13.sp, color = Color.LightGray)
        if (next != null) Text(
            if (ui.problems.isEmpty()) "Bereit" else "Bitte Hinweise beachten",
            fontSize = 13.sp, color = if (ui.problems.isEmpty()) Good else Warn, textAlign = TextAlign.Center,
        )
    }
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
private fun DaysScreen(c: AlarmConfig, actions: UiActions) = ListScreen {
    item { Text(if (c.once) "Ohne Tage: einmalig" else daysText(c), fontSize = 14.sp, color = Accent) }
    items(7) { i ->
        val day = DayOfWeek.entries[i]
        Toggle(DAY_LONG[i], !c.once && c.ringsOn(day)) { actions.change { it.toggled(day) } }
    }
}

@Composable
private fun TimeScreen(c: AlarmConfig, onSave: (Int, Int) -> Unit) {
    val hours = rememberPickerState(24, c.hour)
    val minutes = rememberPickerState(60, c.minute)
    var focus by remember { mutableStateOf(0) }
    Column(
        Modifier.fillMaxSize().padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text("Spätestens wecken", fontSize = 13.sp, color = Accent)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((i, state) in listOf(hours, minutes).withIndex()) {
                if (i == 1) Text(":", fontSize = 30.sp)
                Picker(
                    state = state,
                    contentDescription = if (i == 0) "Stunde ${state.selectedOption}" else "Minute ${state.selectedOption}",
                    modifier = Modifier.size(62.dp, 104.dp),
                    readOnly = false,
                    onSelected = { focus = i },
                ) { v ->
                    Text(
                        "%02d".format(v), fontSize = 32.sp,
                        color = if (v == state.selectedOption) Color.White else Color.Gray,
                    )
                }
            }
        }
        Chip(
            onClick = { onSave(hours.selectedOption, minutes.selectedOption) },
            modifier = Modifier.width(120.dp),
            colors = ChipDefaults.chipColors(backgroundColor = Night, contentColor = Color.White),
            label = { Text("Speichern", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        )
    }
}
