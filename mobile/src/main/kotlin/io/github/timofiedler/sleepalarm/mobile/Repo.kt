package io.github.timofiedler.sleepalarm.mobile

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.SleepPhases
import io.github.timofiedler.sleepalarm.core.Sync
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** Letzter bestätigter Stand der Uhr, der eigene Wunsch und die empfangenen Nächte. */
class Repo(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("phone", Context.MODE_PRIVATE)
    private val dir = File(app.filesDir, "nights")

    /** Was die Uhr zuletzt gemeldet hat; null = noch nie verbunden. */
    val watchConfig: AlarmConfig? get() = prefs.getString("watch", null)?.let(AlarmConfig::decode)
    /** Fehlende Freigaben auf der Uhr; null, solange sie (ältere Version) nichts dazu meldet. */
    val watchProblems: List<String>? get() = prefs.getString("problems", null)?.split(',')?.filter { it.isNotBlank() }
    val watchDeadline: Long get() = prefs.getLong("deadline", 0)
    val wanted: AlarmConfig?
        get() = prefs.getString("wanted", null)?.let(AlarmConfig::decode)

    /** Anzeige und Bearbeitung: der neuere von Wunsch und gemeldetem Stand. */
    val shown: AlarmConfig
        get() {
            val watch = watchConfig ?: AlarmConfig(); val mine = wanted ?: return watch
            return if (Sync.accepts(watch, mine)) mine else watch
        }

    /** true, wenn eine Änderung noch nicht von der Uhr bestätigt ist. */
    val pending: Boolean get() = wanted?.let { Sync.accepts(watchConfig ?: AlarmConfig(), it) } ?: false

    fun change(f: (AlarmConfig) -> AlarmConfig, onError: (String) -> Unit) {
        val new = f(shown).changedFrom(shown).copy(updatedAt = Sync.stamp(shown, System.currentTimeMillis()))
        prefs.edit().putString("wanted", new.encode()).apply()
        changed()
        val r = PutDataMapRequest.create(Sync.CONFIG).apply { dataMap.putString(Sync.KEY_CONFIG, new.encode()) }
        client().putDataItem(r.asPutDataRequest().setUrgent())
            .addOnFailureListener { Log.w(TAG, "senden", it); onError("Senden fehlgeschlagen: ${it.message}") }
    }

    /**
     * Vorlieben aus einer Sicherung übernehmen. Solange die Uhr ihren Wecker noch nie gemeldet hat, wird gewartet:
     * Sonst würde der unbekannte Wecker der Uhr mit den Standardwerten überschrieben und ausgeschaltet.
     */
    fun restorePreferences(c: AlarmConfig, onError: (String) -> Unit) {
        if (watchConfig == null) prefs.edit().putString("restore", c.encode()).apply()
        else change({ it.withPreferencesOf(c) }, onError)
    }

    /** Probe auf der Uhr, Format siehe [Sync.BUZZ]; [done] meldet das Ergebnis in Worten. */
    fun buzz(what: String, done: (String) -> Unit) {
        Wearable.getNodeClient(app).connectedNodes.addOnSuccessListener { nodes ->
            if (nodes.isEmpty()) { done("Uhr nicht erreichbar"); return@addOnSuccessListener }
            nodes.forEach { n ->
                Wearable.getMessageClient(app).sendMessage(n.id, Sync.BUZZ, what.encodeToByteArray())
                    .addOnSuccessListener { done(if (what.startsWith("t:")) "${n.displayName} spielt den Ton" else "${n.displayName} vibriert") }
                    .addOnFailureListener { done("Uhr hat nicht geantwortet") }
            }
        }.addOnFailureListener { done("Keine Verbindung zur Uhr") }
    }

    /** Beim Öffnen alles abholen, was ankam, während die App nicht lief. */
    fun refresh() {
        client().dataItems.addOnSuccessListener { items ->
            val copy = items.map { it.freeze() }
            items.release()
            IO.execute { copy.forEach(::receive) }
        }.addOnFailureListener { Log.w(TAG, "abholen", it) }
    }

    fun receive(item: DataItem) {
        val path = item.uri.path ?: return
        val map = DataMapItem.fromDataItem(item).dataMap
        when {
            path == Sync.STATUS -> onStatus(map.getString(Sync.KEY_CONFIG) ?: return, map.getLong(Sync.KEY_DEADLINE), map.getString(Sync.KEY_PROBLEMS))
            path.startsWith(Sync.NIGHT) -> {
                val deadline = path.removePrefix(Sync.NIGHT).toLongOrNull() ?: return
                val asset = map.getAsset(Sync.KEY_LOG) ?: return
                client().getFdForAsset(asset).addOnSuccessListener(IO) { r ->
                    r.inputStream?.use { onNight(deadline, it.readBytes().decodeToString()) }
                }.addOnFailureListener { Log.w(TAG, "Nacht $deadline", it) }
            }
        }
    }

    fun onStatus(config: String, deadline: Long, problems: String? = null) {
        prefs.edit().putString("watch", config).putLong("deadline", deadline).putString("problems", problems).apply()
        prefs.getString("restore", null)?.let { saved ->
            prefs.edit().remove("restore").apply()
            change({ it.withPreferencesOf(AlarmConfig.decode(saved)) }) {}
        }
        changed()
        PixWidget.update(app)
    }

    fun onNight(deadline: Long, text: String) {
        if (NightLog.parse(text) == null) return
        dir.mkdirs()
        File(dir, "$deadline.csv").writeText(text)
        changed()
        PixWidget.update(app)
    }

    fun nights(): List<NightLog> = files().mapNotNull { NightLog.parse(it.readText()) }

    fun phases(deadline: Long): SleepPhases? =
        phaseFile(deadline).takeIf { it.exists() }?.let { SleepPhases.decode(it.readText()) }?.takeIf { it.blocks.isNotEmpty() }

    fun savePhases(deadline: Long, p: SleepPhases) {
        phaseDir.mkdirs()
        phaseFile(deadline).writeText(p.encode())
        changed()
    }

    private val phaseDir = File(app.filesDir, "phases")
    private fun phaseFile(deadline: Long) = File(phaseDir, "$deadline.txt")

    fun file(deadline: Long) = File(dir, "$deadline.csv")

    private fun files() = dir.listFiles { f -> f.extension == "csv" }.orEmpty().sortedByDescending { it.nameWithoutExtension.toLongOrNull() ?: 0 }

    private fun client(): DataClient = Wearable.getDataClient(app)

    companion object {
        const val TAG = "SleepAlarm"
        val IO = Executors.newSingleThreadExecutor()
        private val listeners = CopyOnWriteArraySet<() -> Unit>()
        fun addListener(l: () -> Unit) { listeners += l }
        fun removeListener(l: () -> Unit) { listeners -= l }
        private fun changed() = listeners.forEach { it() }
    }
}

class WatchListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val repo = Repo(this)
        events.filter { it.type == DataEvent.TYPE_CHANGED }.forEach { repo.receive(it.dataItem.freeze()) }
    }
}
