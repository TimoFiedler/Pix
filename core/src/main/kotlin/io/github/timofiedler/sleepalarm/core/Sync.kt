package io.github.timofiedler.sleepalarm.core

/** Gemeinsame Namen für den Datenabgleich zwischen Uhr und Handy (Wearable Data Layer). */
object Sync {
    /** Handy → Uhr: gewünschte Einstellung. */
    const val CONFIG = "/config"
    /** Uhr → Handy: was auf der Uhr wirklich gilt. Nur das zählt als bestätigt. */
    const val STATUS = "/status"
    /** Uhr → Handy: Nachtprotokoll, gefolgt von der Klingelzeit. */
    const val NIGHT = "/night/"

    /** Handy → Uhr: Probe. Inhalt leer (eingestelltes Muster), "v:MUSTER" oder "t:TON". */
    const val BUZZ = "/buzz"

    const val KEY_CONFIG = "config"
    const val KEY_DEADLINE = "deadline"
    const val KEY_PHASE = "phase"
    const val KEY_LOG = "log"
    /** Fehlende Freigaben auf der Uhr, durch Komma getrennt. */
    const val KEY_PROBLEMS = "problems"

    /** Übernehmen, wenn die Einstellung vom Handy neuer ist als die auf der Uhr. */
    fun accepts(current: AlarmConfig, incoming: AlarmConfig) = incoming.updatedAt > current.updatedAt

    /** Zeitstempel für eine Änderung; auch bei falsch gehender Uhr immer neuer als der bekannte Stand. */
    fun stamp(known: AlarmConfig, now: Long) = maxOf(now, known.updatedAt + 1)
}
