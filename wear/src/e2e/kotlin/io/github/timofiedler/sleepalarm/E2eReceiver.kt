package io.github.timofiedler.sleepalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.AlarmReceiver
import io.github.timofiedler.sleepalarm.alarm.Vibration
import io.github.timofiedler.sleepalarm.core.AlarmTone
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import java.time.LocalDateTime

/** Fernsteuerung für scripts/e2e.sh. Nur im Build-Typ "e2e" enthalten, nie im Release. */
class E2eReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getStringExtra("cmd")) {
            // Weckzeit hat Minutenauflösung: nächste volle Minute, die mindestens "min" Sekunden entfernt ist.
            "alarm" -> {
                val t = LocalDateTime.now().plusSeconds(intent.getIntExtra("min", 30) + 60L)
                AlarmEngine.updateConfig(context) { it.copy(enabled = true, hour = t.hour, minute = t.minute, days = 127, windowMinutes = intent.getIntExtra("early", 0)) }
            }
            "off" -> AlarmEngine.updateConfig(context) { it.copy(enabled = false) }
            "test" -> AlarmEngine.startTest(context, intent.getIntExtra("window", 60) * 1000L, intent.getIntExtra("deadline", 180) * 1000L)
            "cancel-test" -> AlarmEngine.cancelTest(context)
            "pulse-on" -> AlarmEngine.updateConfig(context) { it.copy(heartRate = true) }
            "pulse-off" -> AlarmEngine.updateConfig(context) { it.copy(heartRate = false) }
            "night" -> AlarmEngine.startNight(context)
            // Schlafenszeit in ein bis zwei Minuten: Wecker fünf Stunden danach
            "bedtime" -> {
                val t = LocalDateTime.now().plusMinutes(5 * 60 + 2)
                AlarmEngine.updateConfig(context) { it.copy(enabled = true, hour = t.hour, minute = t.minute, days = 127, windowMinutes = 0, goalMinutes = 300, bedtimeReminder = true) }
            }
            "good-night" -> AlarmReceiver().onReceive(context, Intent(AlarmReceiver.ACTION_GOOD_NIGHT))
            "bedtime-off" -> AlarmEngine.updateConfig(context) { it.copy(bedtimeReminder = false) }
            "nap" -> AlarmEngine.startNap(context, intent.getIntExtra("min", 1))
            "skip" -> AlarmEngine.skipNext(context, intent.getIntExtra("on", 1) == 1)
            "tone" -> AlarmEngine.updateConfig(context) {
                it.copy(tone = AlarmTone.valueOf(intent.getStringExtra("name")!!), toneDelay = intent.getIntExtra("delay", 20), volume = intent.getIntExtra("volume", 70))
            }
            "buzz" -> Vibration.preview(context, VibrationStyle.STRONG)
            // Nur den Messdienst beenden, wie es das System täte; der Plan bleibt bestehen
            "stop-tracking" -> context.stopService(Intent(context, io.github.timofiedler.sleepalarm.night.TrackingService::class.java))
            "dismiss" -> AlarmEngine.dismiss(context)
            "snooze" -> AlarmEngine.snooze(context)
            "kill" -> Process.killProcess(Process.myPid())
        }
    }
}
