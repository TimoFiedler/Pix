package io.github.timofiedler.sleepalarm.design

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Gewellte Keksform im Stil von Material 3 Expressive. [depth] ist die Wellentiefe, [turn] die Drehung in Grad. */
class CookieShape(private val lobes: Int = 9, private val depth: Float = .06f, private val turn: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = min(size.width, size.height) / 2 / (1 + depth)
        val path = Path()
        for (i in 0..STEPS) {
            val a = 2 * PI * i / STEPS
            val d = r * (1 + depth * cos(lobes * a).toFloat())
            val b = a + turn * PI / 180
            val x = size.width / 2 + d * cos(b).toFloat(); val y = size.height / 2 + d * sin(b).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }

    private companion object { const val STEPS = 180 }
}
