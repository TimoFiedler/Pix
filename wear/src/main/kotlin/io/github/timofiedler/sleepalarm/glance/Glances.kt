package io.github.timofiedler.sleepalarm.glance

import android.content.ComponentName
import android.content.Context
import android.os.UserManager
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.log

/** Hält Kachel und Komplikation aktuell. Reine Anzeige: Fehler dürfen das Wecken nie stören. */
object Glances {
    private var shown: Any? = null

    fun refresh(context: Context, s: Schedule) {
        // Empfänger (Wecker, Neustart) dürfen sich nicht mit Diensten verbinden, die App selbst schon.
        val c = context.applicationContext
        // Nur bei sichtbaren Änderungen, sonst drosselt das System die Aktualisierung.
        val now = Triple(s.snooze ?: s.deadline, s.bedtime, s.track != null)
        if (now == shown || !c.getSystemService(UserManager::class.java).isUserUnlocked) return
        shown = now
        try {
            TileService.getUpdater(c).requestUpdate(PixTileService::class.java)
            ComplicationDataSourceUpdateRequester.create(c, ComponentName(c, PixComplicationService::class.java)).requestUpdateAll()
        } catch (e: RuntimeException) { log("GLANCE_FAILED", e) }
    }
}
