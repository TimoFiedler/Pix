package io.github.timofiedler.sleepalarm.night

import android.content.Context
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.NightPlan
import io.github.timofiedler.sleepalarm.log
import java.io.File
import java.io.IOException

/** Eine CSV-Datei je Nacht, benannt nach der Klingelzeit. Format: [NightLog]. */
class NightStore(context: Context) {
    private val dir = File(context.applicationContext.createDeviceProtectedStorageContext().filesDir, "nights")

    fun file(deadline: Long) = File(dir, "$deadline.csv")

    fun all(): List<File> = dir.listFiles { f -> f.extension == "csv" }.orEmpty().sortedBy { it.nameWithoutExtension.toLongOrNull() ?: 0 }

    fun read(deadline: Long): NightLog? = parse(file(deadline))

    /** Unlesbare Dateien gelten als nicht vorhanden; sie dürfen weder Wecken noch Ausschalten stören. */
    private fun parse(f: File): NightLog? = try {
        if (f.exists()) NightLog.parse(f.readText()) else null
    } catch (e: IOException) { log("NIGHT_READ_FAILED", e); null }

    /** Letzte abgeschlossene echte Nacht mit Messwerten; die laufende zählt noch nicht. */
    fun latest(now: Long = System.currentTimeMillis()): NightLog? = all().asReversed().asSequence().mapNotNull(::parse).firstOrNull { n ->
        !n.plan.isTest && n.epochs.isNotEmpty() && (n.plan.deadline <= now || n.events.any { it.second.startsWith("dismiss ") })
    }

    /** Legt die Datei an oder setzt sie nach einem Abbruch fort. */
    fun open(plan: NightPlan) {
        if (!file(plan.deadline).exists()) {
            append(plan.deadline, NightLog.header(plan))
            all().dropLast(KEEP).forEach { it.delete() }
        }
    }

    fun append(deadline: Long, line: String) {
        try {
            dir.mkdirs()
            file(deadline).appendText(line + "\n")
        } catch (e: IOException) { log("NIGHT_WRITE_FAILED", e) } // Speicher voll darf das Wecken nie stören
    }

    /** Ereignis nur dann vermerken, wenn diese Nacht gemessen wurde. */
    fun event(deadline: Long, text: String) {
        if (file(deadline).exists()) append(deadline, NightLog.event(System.currentTimeMillis(), text))
    }

    private companion object { const val KEEP = 60 }
}
