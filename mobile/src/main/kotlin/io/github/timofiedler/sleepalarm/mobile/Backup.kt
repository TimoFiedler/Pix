package io.github.timofiedler.sleepalarm.mobile

import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.SleepPhases
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Sicherung aller Nächte, Schlafphasen und Einstellungen in einer ZIP-Datei. */
class Backup(private val repo: Repo) {
    class Result(val nights: Int, val config: AlarmConfig?)

    fun write(out: OutputStream): Int {
        val nights = repo.nights()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.encodeToByteArray()); zip.closeEntry() }
            entry(CONFIG, repo.shown.encode())
            for (n in nights) {
                val id = n.plan.deadline
                entry("nights/$id.csv", repo.file(id).readText())
                repo.phases(id)?.let { entry("phases/$id.txt", it.encode()) }
            }
        }
        return nights.size
    }

    /** Ergänzt vorhandene Nächte. Dateinamen aus der ZIP werden nie als Pfad benutzt, nur die Zahl darin zählt. */
    fun read(input: InputStream): Result {
        var nights = 0; var config: AlarmConfig? = null; var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val bytes = zip.readBounded(MAX_ENTRY)
                total += bytes.size
                if (total > MAX_TOTAL) throw IOException("Sicherung zu groß")
                val text = bytes.decodeToString()
                val id = Regex("(nights|phases)/(\\d{1,15})\\.(csv|txt)").matchEntire(e.name)
                when {
                    e.name == CONFIG -> config = AlarmConfig.decode(text)
                    id == null -> Unit
                    id.groupValues[1] == "nights" -> if (NightLog.parse(text)?.plan?.deadline == id.groupValues[2].toLong()) { repo.onNight(id.groupValues[2].toLong(), text); nights++ }
                    else -> SleepPhases.decode(text).takeIf { it.blocks.isNotEmpty() }?.let { repo.savePhases(id.groupValues[2].toLong(), it) }
                }
            }
        }
        if (nights == 0 && config == null) throw IOException("Keine Pix-Sicherung")
        return Result(nights, config)
    }

    private fun InputStream.readBounded(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(16_384)
        while (true) {
            val n = read(buffer); if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > max) throw IOException("Eintrag zu groß")
        }
    }

    private companion object {
        const val CONFIG = "einstellungen.txt"
        const val MAX_ENTRY = 4 * 1024 * 1024
        const val MAX_TOTAL = 200L * 1024 * 1024
    }
}
