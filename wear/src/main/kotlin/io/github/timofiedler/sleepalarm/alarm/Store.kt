package io.github.timofiedler.sleepalarm.alarm

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.AlarmState
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.TestPlan

/** Dauerhafter Zustand im gerätegeschützten Speicher (auch vor der ersten Entsperrung lesbar). */
class Store(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences("alarm", Context.MODE_PRIVATE)

    val config: AlarmConfig get() = AlarmConfig.decode(prefs.getString("config", null))

    val state: AlarmState
        get() = AlarmState(
            handledUntil = prefs.getLong("handledUntil", 0),
            phase = Phase.entries.firstOrNull { it.name == prefs.getString("phase", null) } ?: Phase.IDLE,
            activeDeadline = prefs.getLong("activeDeadline", 0),
            activeIsTest = prefs.getBoolean("activeIsTest", false),
            ringStartedAt = prefs.getLong("ringStartedAt", 0),
            snoozeUntil = prefs.getLong("snoozeUntil", 0),
            nightForDeadline = prefs.getLong("nightForDeadline", 0),
            test = prefs.getLong("testDeadline", 0).takeIf { it > 0 }
                ?.let { TestPlan(prefs.getLong("testStart", 0), prefs.getLong("testWindow", 0), it, prefs.getBoolean("testIsNap", false)) },
        )

    // commit() statt apply(): Der Zustand muss auf dem Datenträger sein, bevor es weitergeht.
    @SuppressLint("ApplySharedPref")
    fun save(config: AlarmConfig, s: AlarmState) {
        prefs.edit()
            .putString("config", config.encode())
            .putLong("handledUntil", s.handledUntil)
            .putString("phase", s.phase.name)
            .putLong("activeDeadline", s.activeDeadline)
            .putBoolean("activeIsTest", s.activeIsTest)
            .putLong("ringStartedAt", s.ringStartedAt)
            .putLong("snoozeUntil", s.snoozeUntil)
            .putLong("nightForDeadline", s.nightForDeadline)
            .putLong("testStart", s.test?.startedAt ?: 0)
            .putLong("testWindow", s.test?.windowStart ?: 0)
            .putLong("testDeadline", s.test?.deadline ?: 0)
            .putBoolean("testIsNap", s.test?.nap ?: false)
            .commit()
    }
}
