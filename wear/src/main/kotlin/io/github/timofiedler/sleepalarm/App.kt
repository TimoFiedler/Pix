package io.github.timofiedler.sleepalarm

import android.app.Application
import android.util.Log
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Notifications

const val TAG = "SleepAlarm"

fun log(msg: String, t: Throwable? = null) { if (t == null) Log.i(TAG, msg) else Log.w(TAG, msg, t) }

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        // Bei jedem Prozessstart prüfen: gestellte Wecker werden erneuert, Verpasstes nachgeholt.
        AlarmEngine.evaluate(this, "app-start")
    }
}
