package io.github.timofiedler.sleepalarm

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.expression.VersionBuilders
import androidx.wear.tiles.renderer.TileRenderer
import io.github.timofiedler.sleepalarm.core.NightPlan
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.glance.farDay
import io.github.timofiedler.sleepalarm.glance.pixTile
import io.github.timofiedler.sleepalarm.glance.tileLine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GlanceTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val h = 3_600_000L

    @Test fun `Zeile der Kachel passt zur Lage`() {
        val now = 100 * h
        assertEquals("Kein Wecker gestellt", tileLine(Schedule(), now))
        assertEquals("Noch 7 h 30 min Schlaf", tileLine(Schedule(deadline = now + 7 * h + h / 2, bedtime = now - h), now))
        assertTrue(tileLine(Schedule(deadline = now + 9 * h, bedtime = now + h), now).startsWith("Ins Bett um "))
        assertEquals("Pix misst deinen Schlaf", tileLine(Schedule(deadline = now + h, track = NightPlan(0, 1, 2, false)), now))
        assertTrue(tileLine(Schedule(deadline = now + 56 * h, bedtime = now + 48 * h), now).startsWith("Weckt erst "))
        assertNull(farDay(now + 9 * h, now)); assertEquals(2, farDay(now + 56 * h, now)!!.length)
        assertEquals("Schlummert", tileLine(Schedule(snooze = now + 1), now))
    }

    @Test fun `Kachel laesst sich zeichnen`() {
        val now = System.currentTimeMillis()
        for (dp in listOf(192, 227)) {
            val device = DeviceParametersBuilders.DeviceParameters.Builder().setScreenWidthDp(dp).setScreenHeightDp(dp).setScreenDensity(2f).setFontScale(1f)
                .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND).setDevicePlatform(DeviceParametersBuilders.DEVICE_PLATFORM_WEAR_OS)
                .setRendererSchemaVersion(VersionBuilders.VersionInfo.Builder().setMajor(1).setMinor(500).build()).build()
            val layout = LayoutElementBuilders.Layout.fromLayoutElement(pixTile(app, device, Schedule(deadline = now + 9 * h, bedtime = now + h), now))
            val parent = FrameLayout(app)
            val f = TileRenderer(app, { it.run() }) {}.inflateAsync(layout, ResourceBuilders.Resources.Builder().setVersion("1").build(), parent)
            repeat(20) { if (!f.isDone) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
            assertTrue(f.isDone); f.get()
            val px = View.MeasureSpec.makeMeasureSpec(dp * 2, View.MeasureSpec.EXACTLY)
            parent.measure(px, px); parent.layout(0, 0, dp * 2, dp * 2)
            val b = Bitmap.createBitmap(dp * 2, dp * 2, Bitmap.Config.ARGB_8888); parent.draw(Canvas(b))
            File("build/screens/$dp-tile.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
