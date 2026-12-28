package io.github.timofiedler.sleepalarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Systemwecker ist abgelaufen. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_GOOD_NIGHT) AlarmEngine.startNight(context)
        else AlarmEngine.evaluate(context, intent.action ?: "alarm")
    }

    companion object { const val ACTION_GOOD_NIGHT = "good-night" }
}

/** Neustart, Update, Uhrzeit- oder Zeitzonenwechsel: Android hat Wecker gelöscht oder sie liegen falsch. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in ACTIONS) AlarmEngine.evaluate(context, intent.action!!)
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}
