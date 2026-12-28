package io.github.timofiedler.sleepalarm.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.Sensitivity
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class UiState(
    val config: AlarmConfig = AlarmConfig(),
    val connectedOnce: Boolean = false,
    val pending: Boolean = false,
    val deadline: Long = 0,
    val nights: List<NightLog> = emptyList(),
)

fun format(ms: Long, pattern: String): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.GERMAN))

@Composable
fun PhoneApp(ui: UiState, change: ((AlarmConfig) -> AlarmConfig) -> Unit, share: (NightLog) -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(primary = Color(0xFF9DB7FF), background = Color(0xFF111318), surface = Color(0xFF111318))
    else lightColorScheme(primary = Color(0xFF2F4A8A))
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    MaterialTheme(colors) {
        Surface(Modifier.fillMaxSize()) {
            val night = ui.nights.firstOrNull { it.plan.deadline == open }
            BackHandler(night != null) { open = null }
            if (night != null) NightScreen(night, { open = null }, { share(night) })
            else Home(ui, change) { open = it }
        }
    }
}

@Composable
private fun Home(ui: UiState, change: ((AlarmConfig) -> AlarmConfig) -> Unit, open: (Long) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(ui) }
        item { SettingsCard(ui.config, change) }
        item { Text("Nächte", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge) }
        if (ui.nights.isEmpty()) item {
            Text("Noch keine Daten. Nach dem Ausschalten des Weckers schickt die Uhr die Nacht hierher.")
        }
        items(ui.nights, key = { it.plan.deadline }) { n ->
            Card(Modifier.fillMaxWidth().clickable { open(n.plan.deadline) }) {
                Column(Modifier.padding(16.dp)) {
                    Text(format(n.plan.deadline, "EEEE, d. MMMM"), fontWeight = FontWeight.SemiBold)
                    Text(summary(n))
                }
            }
        }
        item { Text("", Modifier.padding(8.dp)) }
    }
}

/** Kurzfassung: Messdauer und wodurch geweckt wurde. */
fun summary(n: NightLog): String {
    val min = (n.end - n.plan.trackStart) / 60_000
    val ring = n.events.firstOrNull { it.second.startsWith("ring ") }
    val how = when {
        ring == null -> "kein Klingeln"
        ring.second.endsWith("SMART") -> "früh geweckt um ${format(ring.first, "HH:mm")}"
        else -> "zur Weckzeit um ${format(ring.first, "HH:mm")}"
    }
    return "${min / 60} h ${min % 60} min gemessen, $how"
}

@Composable
private fun StatusCard(ui: UiState) = Card(Modifier.fillMaxWidth().padding(top = 16.dp)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Auf der Uhr", style = MaterialTheme.typography.labelLarge)
        Text(
            when {
                !ui.connectedOnce -> "Noch keine Verbindung"
                ui.deadline > System.currentTimeMillis() -> format(ui.deadline, "EEE HH:mm")
                else -> "Kein Wecker aktiv"
            }, style = MaterialTheme.typography.displaySmall,
        )
        Text(
            when {
                !ui.connectedOnce -> "Bitte die App auf der Uhr einmal öffnen. Beide Apps müssen aus demselben Release stammen."
                ui.pending -> "Änderung noch nicht bestätigt. Es gilt die alte Weckzeit, bis die Uhr antwortet."
                else -> "Von der Uhr bestätigt"
            },
            color = if (ui.pending) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCard(c: AlarmConfig, change: ((AlarmConfig) -> AlarmConfig) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SwitchRow("Wecker", c.enabled) { on -> change { it.copy(enabled = on) } }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Spätestens um")
                TextButton({ picking = true }) { Text("%02d:%02d".format(c.hour, c.minute), style = MaterialTheme.typography.headlineMedium) }
            }
            Text(if (c.once) "Ohne Wochentag klingelt er einmal." else "Wochentage")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { d ->
                    FilterChip(!c.once && c.ringsOn(d), { change { it.toggled(d) } }, { Text(listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")[d.ordinal]) })
                }
            }
            Text("Früh wecken, höchstens Minuten vorher")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AlarmConfig.WINDOWS.forEach { w ->
                    FilterChip(c.windowMinutes == w, { change { it.copy(windowMinutes = w) } }, { Text(if (w == 0) "aus" else "$w") })
                }
            }
            Text("Empfindlichkeit")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Sensitivity.entries.forEach { s ->
                    FilterChip(c.sensitivity == s, { change { it.copy(sensitivity = s) } }, { Text(listOf("niedrig", "mittel", "hoch")[s.ordinal]) })
                }
            }
            SwitchRow("Ton nach 20 Sekunden", c.sound) { on -> change { it.copy(sound = on) } }
            SwitchRow("Puls messen (auf der Uhr erlauben)", c.heartRate) { on -> change { it.copy(heartRate = on) } }
        }
    }
    if (picking) TimeDialog(c, { picking = false }) { h, m -> picking = false; change { it.copy(hour = h, minute = m, enabled = true) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(c: AlarmConfig, cancel: () -> Unit, save: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(c.hour, c.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = cancel,
        confirmButton = { Button({ save(state.hour, state.minute) }) { Text("Speichern") } },
        dismissButton = { TextButton(cancel) { Text("Abbrechen") } },
        text = { TimePicker(state) },
    )
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f)); Switch(checked, onChange)
    }
