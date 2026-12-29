package io.github.timofiedler.sleepalarm.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import io.github.timofiedler.sleepalarm.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class PhoneTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var view: View
    private val app = RuntimeEnvironment.getApplication()

    private fun save(name: String) {
        rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle()
        view.invalidate(); rule.waitForIdle()
        val f = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(b)) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Erfundene Beispielnacht, nur für die Darstellung. */
    private fun sample(day: Int = 0, hours: Double = 7.6): NightLog {
        val dl = LocalDate.now().atTime(6, 30 + day % 3 * 7).minusDays(day.toLong()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val start = dl - (hours * 3_600_000L).toLong(); val r = Random(day + 3)
        val count = ((hours * 60 - 15) * 2).toInt(); val end = start + count * 30_000L
        val e = (1..count).map { Epoch(start + it * 30_000L, if (r.nextInt(if (it / 80 % 3 == 0) 14 else 45) == 0) 60 + r.nextFloat() * 600 else r.nextFloat() * 8) }
        val h = (1..count / 10).map { (start + it * 300_000L) to (54f + 5 * kotlin.math.sin(it / 9f) + r.nextFloat() * 4) }
        return NightLog(NightPlan(start, dl - 30 * 60_000, dl, false), e, h,
            listOf(end to "smart moves=2", end to "ring SMART", end + 40_000 to "dismiss user", end + 50_000 to "mood ${Mood.entries[(day + 2) % 3]}"))
    }

    private val week = listOf(sample(0), sample(1, 6.4), sample(2, 8.2), sample(4, 7.0), sample(5, 5.5))
    private val ui = AlarmConfig(enabled = true, days = AlarmConfig.WORKDAYS).let { UiState(it, true, false, next(it), week) }
    private var changed: AlarmConfig? = null
    private val calls = mutableListOf<String>()
    private val actions = PhoneActions({ changed = it(ui.config) }, { calls += "buzz $it" }, {}, {}, playTone = { calls += "tone $it" },
        reserve = { calls += "reserve" }, backup = { calls += "backup" }, restore = { calls += "restore" }, version = "0.4.0")

    /** Nächste Weckzeit so, wie die Startseite sie selbst berechnet. */
    private fun next(c: AlarmConfig) = Planner.nextDeadline(c, System.currentTimeMillis(), ZoneId.systemDefault())!!

    private fun show(state: UiState = ui, dark: Boolean = false) = rule.setContent {
        view = LocalView.current; PixTheme(dark, dynamic = false) { PhoneApp(state, actions) }
    }

    @Test fun `Wecker bedienen`() {
        show(); save("alarm")
        rule.onNodeWithText("Von der Uhr bestätigt").assertExists()
        rule.onNodeWithContentDescription("Samstag").performClick(); assertTrue(changed!!.ringsOn(DayOfWeek.SATURDAY))
        rule.onNodeWithText("45").performClick(); assertEquals(45, changed!!.windowMinutes)
        rule.onNodeWithText("06:30").performClick(); rule.onNodeWithText("Speichern").performClick(); assertEquals(6, changed!!.hour)
    }

    @Test fun `ohne Verbindung und dunkel`() {
        show(UiState(), dark = true); save("alarm_off")
        rule.onNodeWithText("Noch keine Verbindung zur Uhr").assertExists()
        rule.onNodeWithText("Schlaf").performClick(); rule.onNodeWithText("Noch keine Nacht").assertExists(); save("sleep_empty")
    }

    @Test fun `unbestaetigte Aenderung nennt die gueltige Weckzeit`() {
        show(ui.copy(pending = true)); save("alarm_pending")
        rule.onNodeWithText("Dort gilt weiter: ${format(ui.deadline, "EEE HH:mm")}", substring = true).assertExists()
    }

    @Test fun `Uhr vibrieren lassen`() {
        show(); rule.onNodeWithText("Uhr").performClick(); save("watch")
        rule.onNodeWithText("Uhr vibrieren lassen").performClick(); assertEquals(listOf("buzz "), calls)
    }

    /** Bringt das Element in die Bildschirmmitte, also über die Navigationsleiste, und tippt es an. */
    private fun tapVisible(node: SemanticsNodeInteraction) {
        node.performScrollTo()
        val off = node.fetchSemanticsNode().boundsInRoot.center.y - view.height * .5f
        if (off > 0) rule.onRoot().performTouchInput { swipe(center, center.copy(y = (center.y - off).coerceAtLeast(20f)), 1_500) }
        rule.waitForIdle(); node.performClick()
    }

    @Test fun `Muster und Toene waehlen spielt sie vor`() {
        show(ui.copy(problems = listOf("OVERLAY"), health = HealthState.ALLOWED)); rule.onNodeWithText("Uhr").performClick(); save("setup")
        val list = rule.onNode(hasScrollToNodeAction())
        rule.onNodeWithText("ADB-Befehl kopieren").assertExists()
        list.performScrollToNode(hasText("Vibration")); rule.onNodeWithText("Vibration").performClick()
        list.performScrollToNode(hasText("Setzt ein")); list.performScrollToNode(hasText("Vibration")); save("vibration")
        tapVisible(rule.onNodeWithText("Treppe")); assertEquals(VibrationStyle.CLIMB, changed!!.vibration); assertEquals("buzz v:CLIMB", calls.last())
        list.performScrollToNode(hasText("Weckton")); rule.onNodeWithText("Weckton").performClick(); save("tones")
        tapVisible(rule.onNodeWithText("Kalimba")); assertEquals(AlarmTone.KALIMBA, changed!!.tone); assertEquals("tone KALIMBA", calls.last())
        tapVisible(rule.onNodeWithContentDescription("Vögel auf der Uhr anhören")); assertEquals("buzz t:BIRDS", calls.last())
        list.performScrollToNode(hasText("Schlummern")); tapVisible(rule.onNodeWithText("10 min")); assertEquals(10, changed!!.snoozeMinutes)
        list.performScrollToNode(hasText("Kein Medizinprodukt", substring = true)); save("watch_end")
        tapVisible(rule.onNodeWithText("Sichern")); tapVisible(rule.onNodeWithText("Wiederherstellen")); assertEquals(listOf("backup", "restore"), calls.takeLast(2))
    }

    @Test fun `eigene Zeiten, Ueberspringen und Reserve`() {
        val c = ui.config.copy(dayTimes = mapOf(4 to 8 * 60))
        show(ui.copy(config = c, deadline = next(c))); rule.onNodeWithText("Eigene Zeiten je Tag").performClick(); save("day_times")
        rule.onNodeWithText("Freitag").assertExists(); rule.onNodeWithText("Zurücksetzen").performClick(); assertTrue(changed!!.dayTimes.isEmpty())
        rule.onNodeWithText("Diesen Wecker überspringen", substring = true).performClick(); assertEquals(next(c), changed!!.skipAt)
    }

    @Test fun `Reservewecker fuer die naechste Nacht`() {
        show(ui.copy(deadline = System.currentTimeMillis() + 8 * 3_600_000L))
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Reservewecker stellen")); tapVisible(rule.onNodeWithText("Reservewecker stellen"))
        assertEquals("reserve", calls.last())
    }

    @Test fun `uebersprungener Wecker laesst sich zurueckholen`() {
        val skipped = next(ui.config)
        val c = ui.config.copy(skipAt = skipped); show(ui.copy(config = c, deadline = next(c))); save("skipped")
        rule.onNodeWithText(format(skipped, "HH:mm") + " fällt aus. Doch wecken", substring = true).performClick(); assertEquals(0L, changed!!.skipAt)
    }

    @Test fun `Sicherung und Wiederherstellung`() {
        val repo = Repo(app); val n = sample(1)
        val text = (listOf(NightLog.header(n.plan)) + n.epochs.map(NightLog::epoch) + n.events.map { NightLog.event(it.first, it.second) }).joinToString("\n")
        repo.onNight(n.plan.deadline, text); repo.savePhases(n.plan.deadline, samplePhases(n)); repo.onStatus(AlarmConfig(tone = AlarmTone.WAVES).encode(), 0)
        val zip = java.io.ByteArrayOutputStream().also { assertEquals(1, Backup(repo).write(it)) }.toByteArray()
        app.filesDir.resolve("nights").deleteRecursively(); app.filesDir.resolve("phases").deleteRecursively(); assertTrue(repo.nights().isEmpty())
        val result = Backup(repo).read(zip.inputStream())
        assertEquals(1, result.nights); assertEquals(AlarmTone.WAVES, result.config!!.tone); assertEquals(text, repo.file(n.plan.deadline).readText()); assertNotNull(repo.phases(n.plan.deadline))
    }

    @Test fun `Wiederherstellen vor der ersten Verbindung schaltet den Wecker der Uhr nicht aus`() {
        val repo = Repo(app); val watch = AlarmConfig(enabled = true, hour = 5, minute = 45, updatedAt = 50)
        repo.restorePreferences(AlarmConfig(tone = AlarmTone.BELLS), {}); assertNull("noch nichts an die Uhr", repo.wanted)
        repo.onStatus(watch.encode(), 1)
        assertEquals(watch.copy(tone = AlarmTone.BELLS, updatedAt = 0), repo.wanted!!.copy(updatedAt = 0)); assertTrue(repo.pending)
        repo.onStatus(watch.encode(), 1); assertEquals("nur einmal", AlarmTone.BELLS, repo.shown.tone)
    }

    @Test fun `Wiederherstellen behaelt neuere Naechte`() {
        val repo = Repo(app); val old = "N,1,50,100,false\nE,40000,3.0"; val new = "$old\nX,90000,mood FRESH"
        repo.onNight(100, old); val zip = java.io.ByteArrayOutputStream().also { Backup(repo).write(it) }.toByteArray()
        repo.onNight(100, new); Backup(repo).read(zip.inputStream()); assertEquals(new, repo.file(100).readText())
    }

    @Test fun `nach fruehem Wecken gilt die Angabe der Uhr, Reserve nur fuer die naechsten 24 Stunden`() {
        val far = System.currentTimeMillis() + 40 * 3_600_000L
        show(ui.copy(config = AlarmConfig(enabled = true), deadline = far))
        rule.onNodeWithText(format(far, "HH:mm")).assertExists()
        rule.onNodeWithText("Diesen Wecker überspringen", substring = true).performClick(); assertEquals(far, changed!!.skipAt)
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Uhr erinnert an die Schlafenszeit")); rule.onNodeWithText("Reservewecker stellen").assertDoesNotExist()
    }

    @Test fun `fremde oder boesartige Sicherung richtet nichts an`() {
        val repo = Repo(app)
        fun zip(vararg e: Pair<String, String>) = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> e.forEach { (n, t) -> z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }.toByteArray().inputStream()
        for (bad in listOf(zip("a.txt" to "x"), zip("../../nights/5.csv" to "N,1,2,5,false\nE,3,4"), zip("nights/6.csv" to "N,1,2,5,false\nE,3,4"), "kein zip".byteInputStream()))
            assertThrows(java.io.IOException::class.java) { Backup(repo).read(bad) }
        assertTrue(repo.nights().isEmpty())
        // Wiederherstellen stellt den Wecker nicht um
        val mine = AlarmConfig(enabled = true, hour = 5, dayTimes = mapOf(1 to 2))
        val merged = mine.withPreferencesOf(AlarmConfig(enabled = false, hour = 9, tone = AlarmTone.BELLS, skipAt = 9))
        assertEquals(mine.copy(tone = AlarmTone.BELLS), merged)
    }

    @Test fun `jeder Erkenntnis-Satz ist lesbar`() {
        for (i in listOf(Insight.Goal(0, 3), Insight.Goal(2, 3), Insight.MoodSleep(-20), Insight.Weekend(75), Insight.Trend(-4), Insight.Snoozing(15))) assertTrue(insightText(i).endsWith("."))
        assertTrue(insightText(Insight.Snoozing(15)).contains("1,5"))
    }

    @Test fun `Schlafuebersicht und Nacht`() {
        show(dark = true); rule.onNodeWithText("Schlaf").performClick(); save("sleep_dark")
        rule.onNodeWithText("Letzte 7 Tage").assertExists()
        rule.onNodeWithText("min früher", substring = true).performClick(); save("night_dark")
        rule.onRoot().performTouchInput { swipeUp() }; save("night_dark2")
        rule.onNodeWithText("Bewegungen").assertExists()
    }

    @Test fun `Nacht erklaert, warum nicht frueher geweckt wurde`() {
        val n = sample(0); val w = n.plan
        // Wie v0.2.0: eine einzelne Bewegung in der Fenstermitte, geklingelt erst zur Weckzeit
        val epochs = (1..900).map { Epoch(w.deadline - (900 - it) * 30_000L, 3f) }.map { if (it.endMs == w.deadline - 15 * 60_000) it.copy(activity = 120f) else it }
        val late = NightLog(w, epochs, emptyList(), listOf(w.deadline to "ring DEADLINE", w.deadline + 20_000 to "dismiss user"))
        show(ui.copy(nights = listOf(late))); rule.onNodeWithText("Schlaf").performClick(); rule.onNodeWithText("zur Weckzeit geweckt", substring = true).performClick()
        rule.onNodeWithText("Bewegung nicht genutzt").assertExists(); save("night_why")
        for (r in WindowCheck.Result.entries) for (s in Sensitivity.entries) assertTrue(windowText(WindowCheck(r, 30, 50, 12, 1), s).second.isNotBlank())
    }

    /** Erfundene Schlafphasen in 90-Minuten-Zyklen. */
    private fun samplePhases(n: NightLog): SleepPhases {
        val s = n.plan.trackStart; val out = mutableListOf<PhaseBlock>(); var t = s
        val cycle = listOf(Phase4.LIGHT to 25, Phase4.DEEP to 30, Phase4.LIGHT to 15, Phase4.REM to 18, Phase4.AWAKE to 2)
        while (t < n.end) for ((p, m) in cycle) { if (t >= n.end) break; val e = minOf(n.end, t + m * 60_000L); out += PhaseBlock(t, e, p); t = e }
        return SleepPhases(out)
    }

    @Test fun `Health verbinden, warten und lernen`() {
        var connected = 0
        val a = PhoneActions({ changed = it(ui.config) }, {}, {}, {}, connectHealth = { connected++ })
        val state = androidx.compose.runtime.mutableStateOf(ui.copy(health = HealthState.NOT_ALLOWED))
        rule.setContent { view = LocalView.current; PixTheme(true, dynamic = false) { PhoneApp(state.value, a) } }
        rule.onNodeWithText("Schlaf").performClick(); save("health_connect")
        rule.onNodeWithText("Verbinden").performClick(); assertEquals(1, connected)
        state.value = ui.copy(health = HealthState.ALLOWED); rule.onNodeWithText("Noch keine Schlafphasen").assertExists()
        state.value = ui.copy(health = HealthState.ALLOWED, phases = week.take(2).associate { it.plan.deadline to samplePhases(it) })
        rule.onNodeWithText("Pix lernt noch").assertExists()
        // Nur kleine Regungen im leichten Schlaf: "hoch" ist besser als "mittel"
        val quiet = week.map { n -> n.copy(epochs = n.epochs.map { e -> e.copy(activity = if ((e.endMs - n.plan.windowStart) / 30_000 in setOf(6L, 9L)) 40f else 2f) }) }
        val light = quiet.associate { it.plan.deadline to SleepPhases(listOf(PhaseBlock(it.plan.trackStart, it.plan.deadline, Phase4.LIGHT))) }
        state.value = ui.copy(health = HealthState.ALLOWED, nights = quiet, phases = light)
        rule.onNodeWithText("Besser: hoch").assertExists(); save("health_advice")
        rule.onNodeWithText("Empfindlichkeit übernehmen").performClick(); assertEquals(Sensitivity.HIGH, changed!!.sensitivity)
    }

    @Test fun `Nacht zeigt Schlafphasen`() {
        show(ui.copy(phases = mapOf(week[0].plan.deadline to samplePhases(week[0])), health = HealthState.ALLOWED), dark = true)
        rule.onNodeWithText("Schlaf").performClick(); rule.onNodeWithText("min früher", substring = true).performClick()
        rule.onNodeWithText("Schlafphasen").assertExists(); save("night_phases")
    }

    @Test fun `Aufzeichnung mit der besten Ueberschneidung gewinnt`() {
        fun p(a: Long, b: Long) = SleepPhases(listOf(PhaseBlock(a, b, Phase4.DEEP)))
        assertEquals(p(50, 200), Health.best(listOf(p(0, 60), p(50, 200), SleepPhases(emptyList())), 100, 220))
        assertNull(Health.best(listOf(p(0, 60)), 100, 220)); assertNull(Health.best(emptyList(), 0, 1))
        assertEquals(Phase4.REM, Health.phase(6)); assertNull(Health.phase(2))
        val repo = Repo(app); repo.savePhases(7, p(1, 2)); assertEquals(p(1, 2), repo.phases(7)); assertNull(repo.phases(8))
    }

    @Test fun `Uebersicht hell`() { show(); rule.onNodeWithText("Schlaf").performClick(); save("sleep") }

    @Test fun `Widget zeigt Weckzeit und letzte Nacht`() {
        val repo = Repo(app); val now = System.currentTimeMillis()
        val empty = PixWidget.views(app).apply(app, FrameLayout(app))
        assertEquals("Kein Wecker", empty.findViewById<TextView>(R.id.day).text)
        repo.onStatus(AlarmConfig(enabled = true).encode(), now + 3_600_000); repo.onNight(100, (listOf(NightLog.header(NightPlan(0, 50, 100, false))) + (1..120).map { NightLog.epoch(Epoch(it * 30_000L, 3f)) }).joinToString("\n"))
        val v = PixWidget.views(app, now).apply(app, FrameLayout(app))
        assertEquals(format(now + 3_600_000, "HH:mm"), v.findViewById<TextView>(R.id.time).text)
        assertEquals("Letzte Nacht: 1 h · 100 % ruhig", v.findViewById<TextView>(R.id.night).text)
        view = v; v.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 480, 280)
        save("widget")
    }

    @Test fun `Aenderung gilt erst nach Bestaetigung der Uhr`() {
        val repo = Repo(app)
        val old = AlarmConfig(enabled = true, updatedAt = 5)
        repo.onStatus(old.encode(), 1)
        assertFalse(repo.pending); assertEquals(old, repo.shown)
        repo.change({ it.copy(hour = 9) }, {})
        assertTrue(repo.pending); assertEquals(9, repo.shown.hour)
        repo.onStatus(repo.wanted!!.encode(), 2)
        assertFalse(repo.pending)
        // Danach auf der Uhr geändert: die Uhr gewinnt
        repo.onStatus(repo.shown.copy(hour = 4, updatedAt = repo.shown.updatedAt + 1).encode(), 3)
        assertEquals(4, repo.shown.hour); assertFalse(repo.pending)
    }

    @Test fun `Naechte werden gespeichert, Unbrauchbares verworfen`() {
        val repo = Repo(app)
        repo.onNight(7, "Müll"); assertTrue(repo.nights().isEmpty())
        repo.onNight(100, NightLog.header(NightPlan(1, 50, 100, false)) + "\n" + NightLog.epoch(Epoch(40, 3f)))
        assertEquals(1, repo.nights().size)
    }

    @Test fun `Verdichten behaelt Spitzen`() {
        val b = bin(listOf(1L to 1f, 2L to 900f, 60L to 5f, 500L to 9f), 0, 100, 2)
        assertEquals(listOf(25L to 900f, 75L to 5f), b)
    }
}
