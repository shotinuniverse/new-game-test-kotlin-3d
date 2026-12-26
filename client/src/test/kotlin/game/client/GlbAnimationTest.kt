package game.client

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GlbAnimationTest {
    @Test fun evaluatesCubicSplineAndScalesTangentsByTime() {
        val times = floatArrayOf(0f, 2f)
        // Each key has an incoming tangent, value and outgoing tangent.
        val values = floatArrayOf(0f, 0f, 2f, 0f, 2f, 0f)
        assertContentEquals(floatArrayOf(1.5f), GlbAnimation.sample(times, values, 1, 1f, GlbAnimation.Interpolation.CUBICSPLINE))
        assertContentEquals(floatArrayOf(0f), GlbAnimation.sample(times, values, 1, -1f, GlbAnimation.Interpolation.CUBICSPLINE))
        assertContentEquals(floatArrayOf(2f), GlbAnimation.sample(times, values, 1, 3f, GlbAnimation.Interpolation.CUBICSPLINE))
        val rotation = GlbAnimation.sample(times,
            floatArrayOf(0f,0f,0f,0f, 0f,0f,0f,1f, 0f,0f,0f,0f,
                0f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,0f,0f),
            4, 1f, GlbAnimation.Interpolation.CUBICSPLINE, true)
        assertEquals(1f, rotation.sumOf { (it * it).toDouble() }.toFloat(), 0.00001f)
    }
    @Test fun interpolatesAndClampsTranslation() {
        val times = floatArrayOf(0f, 2f)
        val values = floatArrayOf(0f, 2f, 4f, 4f, 6f, 8f)
        assertContentEquals(floatArrayOf(2f, 4f, 6f), GlbAnimation.sample(times, values, 3, 1f, GlbAnimation.Interpolation.LINEAR))
        assertContentEquals(floatArrayOf(0f, 2f, 4f), GlbAnimation.sample(times, values, 3, -1f, GlbAnimation.Interpolation.STEP))
        assertContentEquals(floatArrayOf(4f, 6f, 8f), GlbAnimation.sample(times, values, 3, 3f, GlbAnimation.Interpolation.LINEAR))
        assertFailsWith<IllegalArgumentException> { GlbAnimation.sample(floatArrayOf(1f, 1f), values, 3, 1f, GlbAnimation.Interpolation.LINEAR) }
    }

    @Test fun interpolatesRotationsOnUnitSphere() {
        val q = GlbAnimation.sample(floatArrayOf(0f, 1f), floatArrayOf(0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f), 4, 0.5f, GlbAnimation.Interpolation.LINEAR, true)
        assertEquals(kotlin.math.sqrt(0.5f), q[1], 0.00001f)
        assertEquals(kotlin.math.sqrt(0.5f), q[3], 0.00001f)
    }
}
