package io.github.timofiedler.sleepalarm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import io.github.timofiedler.sleepalarm.alarm.Problem
import io.github.timofiedler.sleepalarm.core.*
import io.github.timofiedler.sleepalarm.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Rendert die Bildschirme nach build/screens und prüft die Bedienung, auf kleiner und großer Uhr. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ScreenshotTest(private val size: Int) {
    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}dp") fun sizes() = listOf(192, 227)
    }

    init { RuntimeEnvironment.setQualifiers("w${size}dp-h${size}dp-small-notlong-round-watch-xhdpi") }

    @get:Rule val rule = createComposeRule()
    private lateinit var view: View

    private fun save(name: String) {
        val f = File("build/screens/$size-$name.png").apply { parentFile!!.mkdirs() }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { view = LocalView.current; content() }
        settle()
    }

    private fun settle() = rule.mainClock.advanceTimeBy(1500)

    /** Scrollt, bis der Text sichtbar und antippbar ist, und tippt ihn an. */
    private fun tap(text: String) { reveal(text); rule.onNodeWithText(text).performClick(); settle() }

    private fun reveal(text: String) {
        repeat(40) {
            val nodes = rule.onAllNodes(hasText(text)).fetchSemanticsNodes()
            if (nodes.any { it.boundsInRoot.center.y < view.height * .8f && it.boundsInRoot.height > 0 }) return
            scroll()
        }
        fail("$text nicht gefunden")
    }

    private fun scroll() {
        rule.onRoot().performTouchInput { swipeUp(startY = height * .65f, endY = height * .4f, durationMillis = 300) }
        settle()
    }

    private val now = System.currentTimeMillis()
    private val config = AlarmConfig(enabled = true, heartRate = true)
    private val night = NightStats.of(NightLog(
        NightPlan(now - 8 * 3_600_000L, now - 1_800_000L, now, false),
        (1..900).map { Epoch(now - 8 * 3_600_000L + it * 30_000L, if (it % 47 == 0 || it in 300..330 && it % 4 == 0) 150f else 3f) },
        listOf(now - 3_600_000L to 52f, now - 1_800_000L to 58f), listOf(now - 1_200_000L to "ring SMART"),
    ))
    private val ui = UiState(config, schedule = Schedule(deadline = now + 7 * 3_600_000L + 40 * 60_000L), lastNight = night)
    private val calls = mutableListOf<String>()
    private var changed: AlarmConfig? = null
    private val actions = UiActions(
        change = { changed = it(config) }, startTest = { calls += "test" }, cancelTest = { calls += "cancel" },
        startNight = { calls += "night" }, stopNight = { calls += "stop" }, previewVibration = { calls += "buzz $it" }, previewTone = { calls += "tone $it" }, startNap = { calls += "nap $it" }, skip = { calls += "skip $it" }, fix = { calls += "fix $it" }, version = "0.4.0",
    )

    @Test fun `Start, Gute Nacht und Schalter`() {
        show { MainApp(ui, actions) }; save("main")
        tap("Gute Nacht"); assertEquals(listOf("night"), calls)
        tap("Wecker"); assertFalse(changed!!.enabled)
        reveal("Einstellungen"); save("main2")
    }

    @Test fun `ausgeschaltet und mit Hinweis`() {
        show { MainApp(UiState(AlarmConfig(), problems = listOf(Problem.OVERLAY)), actions) }; save("off")
        tap(Problem.OVERLAY.text); assertEquals(listOf("fix OVERLAY"), calls)
    }

    @Test fun `Weckzeit stellen`() {
        show { MainApp(ui, actions) }; tap("Spätestens morgen".takeIf { rule.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() } ?: "Spätestens heute"); save("time")
    }

    @Test fun `Vibration waehlen spielt sie vor`() {
        show { MainApp(ui, actions) }; tap("Einstellungen"); save("settings")
        tap("Vibration"); save("vibration")
        tap("Herzschlag"); assertEquals(VibrationStyle.HEARTBEAT, changed!!.vibration); assertEquals(listOf("buzz HEARTBEAT"), calls)
    }

    @Test fun `Schlafziel, Tage und Schnelltest`() {
        show { MainApp(ui, actions) }; tap("Einstellungen")
        tap("Tage"); save("days"); tap("Montag"); assertFalse(changed!!.ringsOn(java.time.DayOfWeek.MONDAY))
    }

    @Test fun `Weckton waehlen spielt ihn vor`() {
        show { MainApp(ui, actions) }; tap("Einstellungen"); tap("Weckton"); save("tone")
        tap("Kalimba"); assertEquals(AlarmTone.KALIMBA, changed!!.tone); assertEquals(listOf("tone KALIMBA"), calls)
    }

    @Test fun `Nickerchen und Ueberspringen`() {
        show { MainApp(ui, actions) }; reveal("Nickerchen"); save("nap_entry")
        tap("Überspringen"); tap("Nickerchen"); save("nap"); tap("20 min"); assertEquals(listOf("skip true", "nap 20"), calls)
    }

    @Test fun `laufendes Nickerchen, uebersprungener Wecker und schwacher Akku`() {
        val nap = AlarmState(test = TestPlan(now, now + 1_200_000, now + 1_200_000, nap = true))
        show { MainApp(ui.copy(config = config.copy(skipUntil = now + 3_600_000), state = nap), actions) }; save("nap_running")
        tap("Doch wecken"); assertEquals(listOf("skip false"), calls)
    }

    @Test fun `schwacher Akku warnt vor der Nacht`() {
        show { MainApp(ui.copy(battery = 18), actions) }; rule.onNodeWithText("Akku 18 %, bitte erst laden").assertExists()
    }

    @Test fun `Schnelltest starten`() {
        show { MainApp(ui, actions) }; tap("Einstellungen"); tap("Schnelltest"); assertEquals(listOf("test"), calls)
    }

    @Test fun `Letzte Nacht`() { show { MainApp(ui, actions) }; tap("Letzte Nacht"); save("night"); scroll(); scroll(); save("night2") }

    @Test fun `Ausschalten braucht Halten`() {
        var off = 0; var snooze = 0
        show { PixTheme { RingScreen(10, { snooze++ }, { off++ }) } }; save("ring")
        val stop = rule.onNodeWithContentDescription("Wecker ausschalten")
        stop.performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(300); stop.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(2000)
        assertEquals("kurzes Tippen darf nicht ausschalten", 0, off)
        stop.performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(600); save("ring_hold"); rule.mainClock.advanceTimeBy(700)
        assertEquals(1, off)
        stop.performTouchInput { up() }
        rule.onNodeWithContentDescription("Schlummern").performClick(); assertEquals(1, snooze)
    }

    @Test fun `Morgenansicht bewertet die Nacht`() {
        val result = mutableListOf<Mood?>()
        show { PixTheme { MorningScreen(night) { result += it } } }; save("morning")
        rule.onNodeWithContentDescription("fit").performClick()
        assertEquals(listOf<Mood?>(Mood.FRESH), result)
    }
}
