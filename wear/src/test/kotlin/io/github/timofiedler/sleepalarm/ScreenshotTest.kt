package io.github.timofiedler.sleepalarm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.timofiedler.sleepalarm.core.AlarmConfig
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Rendert die Bildschirme nach build/screens und prüft die Bedienung. */
@RunWith(RobolectricTestRunner::class)
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var view: View

    private fun save(name: String) {
        val f = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { view = LocalView.current; content() }
        rule.mainClock.advanceTimeBy(500)
    }

    private val config = AlarmConfig(enabled = true)
    private val ui = UiState(config, schedule = Schedule(deadline = System.currentTimeMillis() + 8 * 3_600_000L))
    private var changed: AlarmConfig? = null
    private val actions = UiActions({ changed = it(config) }, {}, {}, {}, {}, {})

    @Test fun `Hauptbildschirm`() { show { MainApp(ui, actions) }; save("main") }

    @Test fun `Weckzeit speichern`() {
        show { MainApp(ui, actions) }
        rule.onNodeWithText("Weckzeit").performClick()
        rule.mainClock.advanceTimeBy(500); save("time")
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(6, changed!!.hour); assertEquals(30, changed!!.minute); assertTrue(changed!!.enabled)
    }

    @Test fun `Ausschalten braucht Halten`() {
        var off = 0
        show { RingScreen({}, { off++ }) }; save("ring")
        rule.onNodeWithText("Aus (halten)").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Aus (halten)").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(2000)
        assertEquals("kurzes Tippen darf nicht ausschalten", 0, off)
        rule.onNodeWithText("Aus (halten)").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1300)
        assertEquals(1, off)
    }
}
