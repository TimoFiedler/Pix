package io.github.timofiedler.sleepalarm.design

import io.github.timofiedler.sleepalarm.core.AlarmTone
import io.github.timofiedler.sleepalarm.core.VibrationStyle

/** Bezeichnungen, die auf Uhr und Handy gleich lauten sollen. */
object Labels {
    /** Name und kurze Beschreibung. */
    fun of(t: AlarmTone): Pair<String, String> = when (t) {
        AlarmTone.CLASSIC -> "Klassisch" to "kurze helle Tonfolge"
        AlarmTone.SUNRISE -> "Morgenröte" to "warme, ruhige Akkorde"
        AlarmTone.BELLS -> "Glockenspiel" to "klar und freundlich"
        AlarmTone.BIRDS -> "Vögel" to "Zwitschern am Morgen"
        AlarmTone.KALIMBA -> "Kalimba" to "weich gezupft"
        AlarmTone.DIGITAL -> "Digital" to "lauter Piepton, schwer zu überhören"
        AlarmTone.WAVES -> "Wellen" to "Meer mit leisen Glocken"
        AlarmTone.FANFARE -> "Fanfare" to "kräftig und fröhlich"
    }

    fun of(v: VibrationStyle): Pair<String, String> = when (v) {
        VibrationStyle.SOFT -> "Sanft" to "langsam anschwellend"
        VibrationStyle.STRONG -> "Kräftig" to "lang und deutlich"
        VibrationStyle.HEARTBEAT -> "Herzschlag" to "Doppelschlag"
        VibrationStyle.WAVE -> "Welle" to "auf und ab"
        VibrationStyle.KNOCK -> "Klopfen" to "dreimal kurz"
        VibrationStyle.CLIMB -> "Treppe" to "Stufe für Stufe stärker"
        VibrationStyle.RAPID -> "Schnell" to "drängende Salven"
        VibrationStyle.SOS -> "SOS" to "drei kurz, drei lang, drei kurz"
    }

    fun delay(seconds: Int): String = if (seconds == 0) "sofort" else "nach $seconds s"
}
