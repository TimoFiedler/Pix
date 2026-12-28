package io.github.timofiedler.sleepalarm

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.RingService
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.alarm.SystemReceiver
import io.github.timofiedler.sleepalarm.core.Phase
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
