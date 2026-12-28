package io.github.timofiedler.sleepalarm.sync

import android.content.Context
import android.os.UserManager
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.alarm.Vibration
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.Sync
import io.github.timofiedler.sleepalarm.log
import io.github.timofiedler.sleepalarm.night.NightStore

/** Abgleich mit dem Handy. Reine Zugabe: Jeder Fehler wird nur protokolliert, der Wecker braucht ihn nie. */
object WearSync {
    fun publishStatus(c: Context, config: AlarmConfig, deadline: Long?, phase: String) = guarded(c) {
        val r = PutDataMapRequest.create(Sync.STATUS).apply {
            dataMap.putString(Sync.KEY_CONFIG, config.encode())
            dataMap.putLong(Sync.KEY_DEADLINE, deadline ?: 0)
            dataMap.putString(Sync.KEY_PHASE, phase)
        }
        // Unveränderte Daten überträgt das System nicht noch einmal.
        Wearable.getDataClient(c).putDataItem(r.asPutDataRequest().setUrgent())
            .addOnFailureListener { log("SYNC_FAILED ${it.message}") }
    }

    fun publishNight(c: Context, deadline: Long) = guarded(c) {
        val file = NightStore(c).file(deadline)
        if (!file.exists()) return@guarded
        val r = PutDataMapRequest.create(Sync.NIGHT + deadline)
        r.dataMap.putAsset(Sync.KEY_LOG, Asset.createFromBytes(file.readBytes()))
        Wearable.getDataClient(c).putDataItem(r.asPutDataRequest())
            .addOnFailureListener { log("SYNC_FAILED ${it.message}") }
    }

    private fun guarded(c: Context, block: () -> Unit) {
        // Vor der ersten Entsperrung laufen die Play-Dienste nicht.
        if (!c.getSystemService(UserManager::class.java).isUserUnlocked) return
        try { block() } catch (e: Exception) { log("SYNC_FAILED", e) }
    }
}

/** Nimmt Einstellungen und Vibrationsproben vom Handy entgegen. */
class ConfigListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == Sync.BUZZ) { log("BUZZ"); Vibration.preview(this, Store(this).config.vibration) }
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED || e.dataItem.uri.path != Sync.CONFIG) continue
            val text = DataMapItem.fromDataItem(e.dataItem).dataMap.getString(Sync.KEY_CONFIG) ?: continue
            val incoming = AlarmConfig.decode(text)
            if (Sync.accepts(Store(this).config, incoming)) {
                log("CONFIG_FROM_PHONE $text")
                AlarmEngine.updateConfig(this) { incoming }
            } else log("CONFIG_FROM_PHONE_OLD")
        }
    }
}
