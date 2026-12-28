package io.github.timofiedler.sleepalarm

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Notifications

const val TAG = "SleepAlarm"

fun log(msg: String, t: Throwable? = null) { if (t == null) Log.i(TAG, msg) else Log.w(TAG, msg, t) }

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        // Bei jedem Prozessstart prüfen. Verzögert, damit der auslösende Empfänger zuerst drankommt:
        // Nur in ihm (Wecker, Neustart) erlaubt Android den Start des Klingeldienstes aus dem Hintergrund.
        Handler(Looper.getMainLooper()).postDelayed({ AlarmEngine.evaluate(this, "app-start") }, 3_000)
    }
}
