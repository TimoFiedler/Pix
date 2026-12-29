package io.github.timofiedler.sleepalarm.mobile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import io.github.timofiedler.sleepalarm.core.NightLog
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val repo by lazy { Repo(this) }
    private var ui by mutableStateOf(UiState())
    private val reload: () -> Unit = {
        Repo.IO.execute {
            val s = load()
            runOnUiThread {
                // Nacht kam gerade erst von der Uhr: gleich die Schlafphasen dazuholen
                val arrived = s.health == HealthState.ALLOWED && s.nights.size > ui.nights.size && ui.health == HealthState.ALLOWED
                ui = s
                if (arrived) syncHealth()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixTheme { PhoneApp(ui, actions) }
        }
    }

    override fun onResume() { super.onResume(); Repo.addListener(reload); reload(); repo.refresh(); syncHealth() }

    @Volatile private var health = HealthState.UNAVAILABLE
    private val healthPermission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (!granted.containsAll(Health.PERMISSIONS)) toast("Ohne Zugriff zeigt Pix keine Schlafphasen")
        syncHealth()
    }

    private fun syncHealth() {
        lifecycleScope.launch(Dispatchers.IO) {
            val h = Health(this@MainActivity)
            health = h.state()
            reload()
            if (health == HealthState.ALLOWED) h.sync(repo)
        }
    }
    override fun onPause() { Repo.removeListener(reload); tones.stop(); super.onPause() }

    private val actions = PhoneActions(
        change = { f -> repo.change(f) { toast(it) } },
        buzz = { repo.buzz(it, ::toast) },
        playTone = { tones.play(it) },
        reserve = ::reserve,
        backup = { saveBackup.launch("pix-sicherung-${LocalDate.now()}.zip") },
        restore = { openBackup.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
        share = ::share,
        copyCommand = {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", ADB_COMMAND))
            toast("Befehl kopiert")
        },
        connectHealth = {
            try { healthPermission.launch(Health.PERMISSIONS) } catch (e: RuntimeException) { toast("Health Connect lässt sich nicht öffnen") }
        },
        openHealth = {
            try { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) } catch (e: RuntimeException) { toast("Health Connect lässt sich nicht öffnen") }
        },
        version = BuildConfig.VERSION_NAME,
    )

    private fun load(): UiState {
        val nights = repo.nights().filter { !it.plan.isTest }
        val phases = nights.mapNotNull { n -> repo.phases(n.plan.deadline)?.let { n.plan.deadline to it } }.toMap()
        return UiState(repo.shown, repo.watchConfig != null, repo.pending, repo.watchDeadline, nights, health, phases, repo.watchProblems)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val tones by lazy { TonePlayer(this) }

    /** Reserve in der Uhr-App des Handys, fünf Minuten nach der Weckzeit. Dort bestätigt man selbst. */
    private fun reserve(deadline: Long) {
        val t = Instant.ofEpochMilli(deadline + 5 * 60_000).atZone(ZoneId.systemDefault())
        try {
            startActivity(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, t.hour).putExtra(AlarmClock.EXTRA_MINUTES, t.minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Reserve für Pix"))
        } catch (e: RuntimeException) { toast("Keine Wecker-App gefunden") }
    }

    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) background("Sichern fehlgeschlagen") {
            val n = (contentResolver.openOutputStream(uri) ?: throw IOException("nicht beschreibbar")).use { Backup(repo).write(it) }
            "$n Nächte gesichert"
        }
    }

    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) background("Wiederherstellen fehlgeschlagen") {
            val r = (contentResolver.openInputStream(uri) ?: throw IOException("nicht lesbar")).use { Backup(repo).read(it) }
            // Den Wecker nicht heimlich verstellen: Vorlieben ja, Weckzeit und Ein/Aus bleiben, wie sie sind.
            r.config?.let { c -> runOnUiThread { repo.change({ it.withPreferencesOf(c) }) { m -> toast(m) } } }
            "${r.nights} Nächte wiederhergestellt"
        }
    }

    private fun background(failure: String, work: () -> String) = Repo.IO.execute {
        val message = try { work() } catch (e: Exception) { Log.w(Repo.TAG, failure, e); "$failure: ${e.message}" }
        runOnUiThread { toast(message); reload() }
    }

    private fun share(night: NightLog) {
        val out = File(cacheDir, "export/nacht-${night.plan.deadline}.csv").apply { parentFile!!.mkdirs() }
        repo.file(night.plan.deadline).copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", out)
        startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Nacht exportieren"))
    }

    private companion object {
        const val ADB_COMMAND = "adb shell appops set io.github.timofiedler.sleepalarm SYSTEM_ALERT_WINDOW allow"
    }
}
