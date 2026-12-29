package io.github.timofiedler.sleepalarm.alarm

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

enum class Problem(val text: String, val hint: String = "Antippen zum Beheben") {
    NOTIFICATIONS("Benachrichtigungen erlauben"),
    FULL_SCREEN("Vollbild-Wecker erlauben"),
    EXACT("Exakte Wecker erlauben"),
    OVERLAY("Weckanzeige freigeben", "per ADB, siehe Anleitung"),
    PULSE("Körpersensoren erlauben"),
    PULSE_BACKGROUND("Puls immer erlauben"),
}

/** Prüft, ob der Uhr noch Freigaben fehlen. Die Handy-App zeigt dieselbe Liste. */
object Setup {
    fun problems(c: Context): List<Problem> = buildList {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) add(Problem.NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) add(Problem.FULL_SCREEN)
        if (!AlarmEngine.canScheduleExact(c)) add(Problem.EXACT)
        if (!Settings.canDrawOverlays(c)) add(Problem.OVERLAY)
        if (Store(c).config.heartRate) {
            if (!has(c, Manifest.permission.BODY_SENSORS)) add(Problem.PULSE)
            else if (Build.VERSION.SDK_INT >= 33 && !has(c, Manifest.permission.BODY_SENSORS_BACKGROUND)) add(Problem.PULSE_BACKGROUND)
        }
    }

    fun has(c: Context, permission: String) = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
