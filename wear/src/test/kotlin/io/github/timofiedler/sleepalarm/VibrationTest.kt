package io.github.timofiedler.sleepalarm

import io.github.timofiedler.sleepalarm.alarm.Vibration
import io.github.timofiedler.sleepalarm.core.VibrationStyle
import org.junit.Assert.*
import org.junit.Test

class VibrationTest {
    @Test fun `Muster sind gueltig und steigern sich`() {
        for (style in VibrationStyle.entries) {
            val low = Vibration.pattern(style, 0f); val high = Vibration.pattern(style, 5f)
            for (p in listOf(low, high)) {
                assertEquals(p.timings.size, p.amplitudes.size)
                assertTrue(p.amplitudes.all { it in 0..255 }); assertTrue(p.timings.sum() > 0)
                assertEquals("Pause am Ende, sonst brummt es durch", 0, p.amplitudes.last())
            }
            assertTrue("$style", high.amplitudes.max() > low.amplitudes.max())
        }
        assertEquals("kräftig heißt volle Stärke", 255, Vibration.pattern(VibrationStyle.STRONG, 1f).amplitudes.max())
    }
}
