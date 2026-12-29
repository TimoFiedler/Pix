package io.github.timofiedler.sleepalarm.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.timofiedler.sleepalarm.BuildConfig
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Notifications
import io.github.timofiedler.sleepalarm.alarm.Problem
import io.github.timofiedler.sleepalarm.alarm.Setup
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.alarm.Tone
import io.github.timofiedler.sleepalarm.alarm.Vibration
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.AlarmTone
import io.github.timofiedler.sleepalarm.core.NightStats
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.core.WindowCheck
import io.github.timofiedler.sleepalarm.log
import io.github.timofiedler.sleepalarm.night.NightStore

class MainActivity : ComponentActivity() {
    private var ui by mutableStateOf(UiState())
    private var askedBackground = false
    private val refresh: () -> Unit = { runOnUiThread { load() } }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        load()
        // Nachts startet die Messung von selbst, dafür braucht es "Immer zulassen": gleich mit erledigen.
        if (granted && ui.problems.contains(Problem.PULSE_BACKGROUND) && !askedBackground) {
            askedBackground = true
            fix(Problem.PULSE_BACKGROUND)
            return@registerForActivityResult
        }
        // Dauerhaft abgelehnt: Android zeigt keinen Dialog mehr, also in die Einstellungen führen.
        if (!granted) open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load()
        val actions = UiActions(
            change = { f ->
                val before = ui.config
                AlarmEngine.updateConfig(this, f)
                if (!before.heartRate && Store(this).config.heartRate && !has(Manifest.permission.BODY_SENSORS)) fix(Problem.PULSE)
                else askNotifications()
            },
            startTest = { AlarmEngine.startTest(this); askNotifications() },
            cancelTest = { AlarmEngine.cancelTest(this) },
            startNight = { AlarmEngine.startNight(this); askNotifications() },
            stopNight = { AlarmEngine.stopNight(this) },
            previewVibration = { Vibration.preview(this, it) },
            previewTone = { Tone.preview(this, it) },
            startNap = { AlarmEngine.startNap(this, it); askNotifications() },
            skip = { AlarmEngine.skipNext(this, it) },
            fix = ::fix,
            version = BuildConfig.VERSION_NAME,
        )
        if (savedInstanceState == null) goodNight(intent)
        setContent { MainApp(ui, actions) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); goodNight(intent) }

    /** "Gute Nacht" auf der Kachel angetippt. */
    private fun goodNight(i: Intent) {
        // Aus der App-Übersicht geöffnet liefert Android den alten Aufruf noch einmal.
        val replay = i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (i.getBooleanExtra(EXTRA_GOOD_NIGHT, false) && !replay) AlarmEngine.startNight(this)
        i.removeExtra(EXTRA_GOOD_NIGHT)
    }

    companion object { const val EXTRA_GOOD_NIGHT = "goodNight" }

    override fun onResume() {
        super.onResume()
        AlarmEngine.addListener(refresh)
        AlarmEngine.evaluate(this, "ui")
        if (Store(this).state.phase == Phase.RINGING) startActivity(Notifications.ringActivityIntent(this))
    }

    override fun onPause() { AlarmEngine.removeListener(refresh); Tone.stopPreview(); super.onPause() }

    private fun load() {
        val store = Store(this)
        val night = NightStore(this).latest()
        ui = UiState(store.config, store.state, AlarmEngine.preview(this), Setup.problems(this), night?.let(NightStats::of), night?.let { WindowCheck.of(it, store.config.sensitivity) }, battery())
    }

    private fun battery(): Int = getSystemService(BatteryManager::class.java).run {
        if (isCharging) 100 else getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 1..100 } ?: 100
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS) && (ui.config.enabled || ui.state.test != null)) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun has(p: String) = Setup.has(this, p)

    private fun fix(p: Problem) {
        val pkg = Uri.parse("package:$packageName")
        when (p) {
            Problem.NOTIFICATIONS ->
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            Problem.FULL_SCREEN ->
                if (Build.VERSION.SDK_INT >= 34) open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            // Ab Wear OS 4 fehlt diese Einstellungsseite meist, dann hilft nur der ADB-Befehl.
            Problem.OVERLAY -> if (!open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))) {
                Toast.makeText(this, "Nur per ADB möglich, Befehl steht in der Anleitung", Toast.LENGTH_LONG).show()
            }
            Problem.PULSE -> permission.launch(Manifest.permission.BODY_SENSORS)
            Problem.PULSE_BACKGROUND ->
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.BODY_SENSORS_BACKGROUND)
            Problem.EXACT ->
                if (Build.VERSION.SDK_INT >= 31) open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
        }
    }

    private fun open(i: Intent): Boolean =
        try { startActivity(i); true } catch (e: RuntimeException) { log("SETTINGS_FAILED", e); false }
}

class UiActions(
    val change: ((AlarmConfig) -> AlarmConfig) -> Unit,
    val startTest: () -> Unit,
    val cancelTest: () -> Unit,
    val startNight: () -> Unit,
    val stopNight: () -> Unit,
    val previewVibration: (VibrationStyle) -> Unit,
    val previewTone: (AlarmTone) -> Unit,
    val startNap: (Int) -> Unit,
    val skip: (Boolean) -> Unit,
    val fix: (Problem) -> Unit,
    val version: String = "",
)
