package io.github.timofiedler.sleepalarm

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Notifications
import io.github.timofiedler.sleepalarm.alarm.RingService
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.alarm.SystemReceiver
import io.github.timofiedler.sleepalarm.alarm.Tone
import io.github.timofiedler.sleepalarm.alarm.Vibration
import io.github.timofiedler.sleepalarm.core.AlarmTone
import io.github.timofiedler.sleepalarm.core.Epoch
import io.github.timofiedler.sleepalarm.core.NightLog
import io.github.timofiedler.sleepalarm.core.NightPlan
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import io.github.timofiedler.sleepalarm.night.NightStore
import io.github.timofiedler.sleepalarm.night.TrackingService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class AlarmEngineTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms

    private fun enableIn(minutes: Long) {
        val t = LocalDateTime.now().plusMinutes(minutes)
        AlarmEngine.updateConfig(app) { it.copy(enabled = true, hour = t.hour, minute = t.minute) }
    }

    @Test fun `stellt Deadline und Kontrollwecker als echte Wecker`() {
        enableIn(600)
        val clocks = alarms.filter { it.alarmClockInfo != null }.map { it.triggerAtMs }.sorted()
        assertEquals(2, clocks.size)
        assertEquals(60_000, clocks[1] - clocks[0])
    }

    @Test fun `Ausschalten loescht alle Systemwecker`() {
        enableIn(600)
        AlarmEngine.updateConfig(app) { it.copy(enabled = false) }
        assertTrue(alarms.isEmpty())
    }

    @Test fun `nach Neustart wird neu gestellt`() {
        enableIn(600)
        val before = alarms.map { it.triggerAtMs }.sorted()
        app.getSystemService(AlarmManager::class.java).cancelAll()
        assertTrue(alarms.isEmpty())
        SystemReceiver().onReceive(app, Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
        assertEquals(before, alarms.map { it.triggerAtMs }.sorted())
    }

    @Test fun `frueh geweckt bleibt die Deadline gestellt, danach naechster Tag`() {
        enableIn(20)
        val deadline = AlarmEngine.preview(app).deadline!!
        AlarmEngine.smartRing(app, deadline, false)
        assertEquals(Phase.RINGING, Store(app).state.phase)
        val started = generateSequence { shadowOf(app).nextStartedService }.map { it.component!!.className }.toList()
        assertTrue("Messung vor dem Klingeln: $started", TrackingService::class.java.name == started.first())
        assertTrue("Klingeldienst: $started", RingService::class.java.name in started)
        assertTrue(alarms.any { it.triggerAtMs == deadline })
        AlarmEngine.dismiss(app)
        assertEquals(Phase.IDLE, Store(app).state.phase)
        assertTrue(AlarmEngine.preview(app).deadline!! > deadline)
    }

    private val vibrator get() = shadowOf(app.getSystemService(android.os.Vibrator::class.java))

    @Test fun `Vibrationsprobe stoert den klingelnden Wecker nicht`() {
        enableIn(20); Vibration.preview(app, VibrationStyle.STRONG); assertTrue(vibrator.isVibrating)
        Vibration.cancel(app)
        AlarmEngine.smartRing(app, AlarmEngine.preview(app).deadline!!, false)
        Vibration.preview(app, VibrationStyle.STRONG); assertFalse(vibrator.isVibrating)
    }

    @Test fun `laufende Nacht ist nicht die letzte Nacht`() {
        val now = System.currentTimeMillis(); val store = NightStore(app)
        fun night(deadline: Long) { store.open(NightPlan(deadline - 1000, deadline, deadline, false)); store.append(deadline, NightLog.epoch(Epoch(deadline, 1f))) }
        night(now - 80_000_000); night(now + 9_000_000)
        assertEquals(now - 80_000_000, store.latest(now)!!.plan.deadline)
        store.event(now + 9_000_000, "dismiss user")
        assertEquals("früh geweckt zählt", now + 9_000_000, store.latest(now)!!.plan.deadline)
    }

    @Test fun `Nickerchen und Ueberspringen lassen den Rest unberuehrt`() {
        enableIn(600); val deadline = AlarmEngine.preview(app).deadline!!
        AlarmEngine.startNap(app, 20)
        assertTrue(Store(app).state.test!!.nap); assertEquals(deadline, AlarmEngine.preview(app).deadline)
        assertTrue(alarms.any { it.triggerAtMs == Store(app).state.test!!.deadline && it.alarmClockInfo != null })
        AlarmEngine.cancelTest(app)
        AlarmEngine.skipNext(app, true)
        assertTrue(AlarmEngine.preview(app).deadline!! > deadline); assertFalse(alarms.any { it.triggerAtMs == deadline })
        AlarmEngine.skipNext(app, false); assertEquals(deadline, AlarmEngine.preview(app).deadline)
    }

    @Test fun `Schnelltest verdraengt kein Nickerchen, Beenden wirkt auch beim Schlummern`() {
        enableIn(600); AlarmEngine.startNap(app, 20); val nap = Store(app).state.test
        AlarmEngine.startTest(app); assertEquals(nap, Store(app).state.test)
        AlarmEngine.updateState(app, "t") { io.github.timofiedler.sleepalarm.core.Planner.ringing(it, nap!!.deadline, true, nap.deadline) }
        AlarmEngine.snooze(app); assertEquals(Phase.SNOOZED, Store(app).state.phase)
        AlarmEngine.cancelTest(app); assertEquals(Phase.IDLE, Store(app).state.phase); assertNull(Store(app).state.test)
    }

    @Test fun `Schlummern folgt der Einstellung`() {
        enableIn(20); AlarmEngine.updateConfig(app) { it.copy(snoozeMinutes = 10) }
        AlarmEngine.smartRing(app, AlarmEngine.preview(app).deadline!!, false); AlarmEngine.snooze(app)
        assertEquals(10 * 60_000L, Store(app).state.run { snoozeUntil - ringStartedAt })
    }

    @Test fun `jeder Weckton laesst sich laden`() {
        for (t in AlarmTone.entries) app.resources.openRawResourceFd(Tone.resource(t)).use { assertTrue("$t", it.length > 2_000) }
        assertEquals(AlarmTone.entries.size, AlarmTone.entries.map(Tone::resource).toSet().size)
    }

    @Test fun `unlesbare Nachtdatei schadet nicht`() {
        val store = NightStore(app); store.open(NightPlan(1, 2, 3, false)); store.file(3).delete(); store.file(3).mkdir()
        assertNull(store.read(3)); assertNull(store.latest())
    }

    @Test fun `Aenderung raeumt die Schlafenszeit-Meldung weg`() {
        val shown = { shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).size() }
        enableIn(600); Notifications.showBedtime(app, 1); assertEquals(1, shown())
        AlarmEngine.updateConfig(app) { it.copy(enabled = false) }; assertEquals(0, shown())
        Notifications.showBedtime(app, 1); AlarmEngine.startNight(app); assertEquals("auch ohne Wecker", 0, shown())
    }

    @Test fun `Schnelltest veraendert den echten Wecker nicht`() {
        enableIn(600)
        val deadline = AlarmEngine.preview(app).deadline
        AlarmEngine.startTest(app)
        assertEquals(deadline, AlarmEngine.preview(app).deadline)
        assertNotNull(AlarmEngine.preview(app).testDeadline)
        AlarmEngine.cancelTest(app)
        assertNull(AlarmEngine.preview(app).testDeadline)
    }
}
