package io.github.timofiedler.sleepalarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.AlarmState
import io.github.timofiedler.sleepalarm.core.Mood
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.RingReason
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.core.TestPlan
import io.github.timofiedler.sleepalarm.glance.Glances
import io.github.timofiedler.sleepalarm.log
import io.github.timofiedler.sleepalarm.night.NightStore
import io.github.timofiedler.sleepalarm.night.TrackingService
import io.github.timofiedler.sleepalarm.sync.WearSync
import io.github.timofiedler.sleepalarm.ui.MainActivity
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Einzige Stelle, die Zustand ändert und Systemwecker stellt. Jeder Auslöser (Wecker, Neustart,
 * Uhrzeitänderung, Bedienung) landet in [evaluate]; die Entscheidung trifft [Planner].
 */
object AlarmEngine {
    private enum class Slot { DEADLINE, TEST, SNOOZE, WATCHDOG, TRACK, BEDTIME }

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    fun preview(context: Context, now: Long = System.currentTimeMillis()): Schedule =
        Store(context).let { Planner.plan(it.config, it.state, now, ZoneId.systemDefault()) }

    @Synchronized
    fun evaluate(context: Context, cause: String) {
        val now = System.currentTimeMillis()
        val store = Store(context)
        if (Planner.expired(store.state, now)) { dismiss(context, "expired"); return }
        val s = Planner.plan(store.config, store.state, now, ZoneId.systemDefault())
        // Erst Systemwecker stellen, dann klingeln: Scheitert das Klingeln, greift der Kontrollwecker.
        arm(context, s)
        log("EVALUATE cause=$cause phase=${store.state.phase} deadline=${s.deadline} test=${s.testDeadline} snooze=${s.snooze} watchdog=${s.watchdog} ring=${s.ringNow}")
        s.ringNow?.let { startRinging(context, store, it, s.ringDeadline, s.ringIsTest, now) }
        if (!TrackingService.sync(context, s.track) && cause != "alarm.TRACK") retrySoon(context, Slot.TRACK)
        WearSync.publishStatus(context, store.config, s.deadline, store.state.phase.name, Setup.problems(context))
        if (cause == "alarm.BEDTIME" && store.config.bedtimeReminder && s.track == null) Notifications.showBedtime(context, s.deadline)
        Glances.refresh(context, s)
        notifyListeners()
    }

    /** Früh wecken (leichter Schlaf erkannt). Die Deadline bleibt gestellt, bis ausgeschaltet wird. */
    @Synchronized
    fun smartRing(context: Context, deadline: Long, isTest: Boolean) {
        val store = Store(context)
        if (store.state.phase != Phase.IDLE) return
        startRinging(context, store, RingReason.SMART, deadline, isTest, System.currentTimeMillis())
        evaluate(context, "smart")
    }

    private fun startRinging(c: Context, store: Store, reason: RingReason, deadline: Long, isTest: Boolean, now: Long) {
        if (reason != RingReason.RESUMED) {
            store.save(store.config, Planner.ringing(store.state, deadline, isTest, now))
            NightStore(c).event(deadline, "ring $reason")
        }
        if (!RingService.start(c, reason)) retrySoon(c, Slot.WATCHDOG)
    }

    @Synchronized
    fun dismiss(context: Context, cause: String = "user") {
        val store = Store(context)
        val before = store.state
        val (c, s) = Planner.dismissed(store.config, before, System.currentTimeMillis())
        store.save(c, s)
        log("DISMISS cause=$cause deadline=${before.activeDeadline}")
        NightStore(context).event(before.activeDeadline, "dismiss $cause")
        RingService.stop(context)
        evaluate(context, "dismiss")
        if (!before.activeIsTest) WearSync.publishNight(context, before.activeDeadline)
    }

    @Synchronized
    fun snooze(context: Context, cause: String = "user") {
        val store = Store(context)
        val now = System.currentTimeMillis()
        if (store.state.phase == Phase.IDLE) return
        val duration = store.config.snoozeMinutes * Planner.MINUTE
        store.save(store.config, Planner.snoozed(store.state, now, duration))
        log("SNOOZE cause=$cause until=${now + duration}")
        NightStore(context).event(store.state.activeDeadline, "snooze $cause")
        RingService.stop(context)
        evaluate(context, "snooze")
    }

    /** Klingelt seit Minuten niemand hörbar zu: Pause und erneut, nach einer Stunde aufgeben. */
    fun ringTimeout(context: Context) {
        if (System.currentTimeMillis() > Store(context).state.activeDeadline + Planner.GRACE) dismiss(context, "timeout")
        else snooze(context, "timeout")
    }

    @Synchronized
    fun updateConfig(context: Context, change: (AlarmConfig) -> AlarmConfig) {
        val store = Store(context)
        val old = store.config
        val now = System.currentTimeMillis()
        val new = change(old).changedFrom(old).let { if (it.updatedAt == old.updatedAt) it.copy(updatedAt = now) else it }
        val state = Planner.edited(old, new, store.state, now, ZoneId.systemDefault())
        val stopped = store.state.phase == Phase.RINGING && state.phase == Phase.IDLE
        store.save(new, state)
        if (stopped) RingService.stop(context)
        // Eine offene Erinnerung nennt sonst weiter die alte Weckzeit.
        Notifications.cancelBedtime(context)
        evaluate(context, "config")
    }

    /** Schnelltest: Weckfenster beginnt nach [windowMs], spätestens nach [deadlineMs] klingelt es. */
    fun startTest(context: Context, windowMs: Long = 60_000, deadlineMs: Long = 3 * 60_000) {
        val now = System.currentTimeMillis()
        // Test und Nickerchen teilen sich einen Platz: Ein laufendes Nickerchen darf nicht verschwinden.
        if (Store(context).state.test?.let { it.nap && it.deadline > now } == true) return
        updateState(context, "test-start") { it.copy(test = TestPlan(now, now + windowMs, now + deadlineMs)) }
    }

    /** Messung sofort beginnen statt erst kurz vor dem Weckfenster. */
    fun startNight(context: Context) {
        Notifications.cancelBedtime(context)
        val s = preview(context)
        val deadline = s.deadline ?: return
        if (deadline - System.currentTimeMillis() > Planner.NIGHT_MAX) return
        updateState(context, "night-start") { it.copy(nightForDeadline = deadline) }
    }

    fun stopNight(context: Context) = updateState(context, "night-stop") { it.copy(nightForDeadline = 0) }

    /** Morgendliche Einschätzung zur Nacht merken und mit ans Handy schicken. */
    fun rateNight(context: Context, deadline: Long, mood: Mood) {
        NightStore(context).event(deadline, "mood ${mood.name}")
        WearSync.publishNight(context, deadline)
        notifyListeners()
    }

    /** Nickerchen: klingelt nach [minutes], unabhängig vom eingestellten Wecker. */
    fun startNap(context: Context, minutes: Int) {
        val now = System.currentTimeMillis(); val end = now + minutes * Planner.MINUTE
        updateState(context, "nap-start") { it.copy(test = TestPlan(now, end, end, nap = true)) }
    }

    /** Nächste Klingelzeit ausfallen lassen; [false] nimmt es zurück. */
    fun skipNext(context: Context, skip: Boolean) {
        val next = preview(context).deadline
        updateConfig(context) { it.copy(skipAt = if (skip && next != null) next else 0) }
    }

    /** Beendet Test oder Nickerchen, auch wenn es gerade klingelt oder schlummert. */
    fun cancelTest(context: Context) {
        val s = Store(context).state
        if (s.phase != Phase.IDLE && s.activeIsTest) dismiss(context, "cancel")
        else updateState(context, "test-cancel") { it.copy(test = null) }
    }

    @Synchronized
    internal fun updateState(context: Context, cause: String, change: (AlarmState) -> AlarmState) {
        val store = Store(context)
        store.save(store.config, change(store.state))
        evaluate(context, cause)
    }

    private fun notifyListeners() = listeners.forEach { it() }

    // --- Systemwecker ---

    private fun arm(context: Context, s: Schedule) {
        set(context, Slot.DEADLINE, s.deadline)
        set(context, Slot.TEST, s.testDeadline)
        set(context, Slot.SNOOZE, s.snooze)
        set(context, Slot.WATCHDOG, s.watchdog)
        set(context, Slot.TRACK, s.trackStart)
        set(context, Slot.BEDTIME, s.reminder)
    }

    /**
     * Android verbietet Dienststarts aus dem Hintergrund, z. B. wenn die Einstellung vom Handy kommt.
     * Aus einem exakten Systemwecker heraus sind sie erlaubt, also gleich einen stellen.
     */
    private fun retrySoon(context: Context, slot: Slot) {
        log("RETRY slot=$slot")
        set(context, slot, System.currentTimeMillis() + 3_000)
    }

    private fun set(context: Context, slot: Slot, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, AlarmReceiver::class.java).setAction("alarm.${slot.name}")
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val op = PendingIntent.getBroadcast(context, slot.ordinal, intent, flags)
        if (at == null) { am.cancel(op); return }
        try {
            if (slot == Slot.TRACK || slot == Slot.BEDTIME) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
            } else {
                // setAlarmClock wird von Doze und App-Standby nie verzögert.
                val show = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags)
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), op)
            }
        } catch (e: SecurityException) {
            // Exakte Wecker entzogen (nur Android 12 möglich): besser ungenau als gar nicht.
            log("EXACT_DENIED slot=$slot", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
    }

    fun canScheduleExact(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
}
