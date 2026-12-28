package io.github.timofiedler.sleepalarm.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.timofiedler.sleepalarm.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class PhoneTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var view: View
    private val app = RuntimeEnvironment.getApplication()

    private fun save(name: String) {
        val f = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(b)) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Erfundene Beispielnacht, nur für die Darstellung. */
    private fun sample(): NightLog {
        val dl = 1_772_000_000_000L; val start = dl - 8 * 3_600_000L; val r = Random(3)
        val plan = NightPlan(start, dl - 30 * 60_000, dl, false)
        val e = (1..940).map { Epoch(start + it * 30_000L, if (r.nextInt(18) == 0) r.nextFloat() * 700 else r.nextFloat() * 8) }
        val h = (1..95).map { (start + it * 300_000L) to (54f + 5 * kotlin.math.sin(it / 9f) + r.nextFloat() * 4) }
        val end = start + 940 * 30_000L
        return NightLog(plan, e, h, listOf(end to "smart moves=2", end to "ring SMART", end + 40_000 to "dismiss user"))
    }

    @Test fun `Startseite und Nacht`() {
        val ui = UiState(AlarmConfig(enabled = true), true, false, System.currentTimeMillis() + 3_600_000, listOf(sample()))
        var changed: AlarmConfig? = null
        rule.setContent { view = LocalView.current; PhoneApp(ui, { changed = it(ui.config) }, {}) }
        save("home")
        rule.onNodeWithText("45").performClick()
        assertEquals(45, changed!!.windowMinutes)
        rule.onNodeWithText("Von der Uhr bestätigt").assertExists()
    }

    @Test fun `Nachtansicht`() {
        rule.setContent { view = LocalView.current; androidx.compose.material3.MaterialTheme { androidx.compose.material3.Surface { NightScreen(sample(), {}, {}) } } }
        rule.waitForIdle(); save("night")
        rule.onNodeWithText("Leichter Schlaf erkannt (moves=2)", substring = true).assertExists()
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
