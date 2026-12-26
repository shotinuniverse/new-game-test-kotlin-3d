package game.client

import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import game.shared.WindState
import kotlin.math.sin

/** Lightweight world-space rain streaks; amount is the interpolated weather rainAmount. */
internal object RainRenderer {
    private const val DROPS = 320
    private val hash = FloatArray(DROPS) { i ->
        var x = (i + 1) * 747796405
        x = (x xor (x ushr 16)) * 0x45d9f3b
        ((x xor (x ushr 16)) and 0xFFFF) / 65535f
    }

    fun draw(camera: Vector3f, time: Float, rainAmount: Float,
             wind: WindState = WindState(0.82f, 0.42f, 0.55f)) {
        if (rainAmount <= 0.002f) return
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_CULL_FACE)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        glBegin(GL_LINES)
        for (i in 0 until DROPS) {
            val h = hash[i]
            val h2 = hash[(i * 37 + 11) % DROPS]
            val x = camera.x + (h - 0.5f) * 26f + sin(time * 0.7f + i) * 0.35f
            val z = camera.z + (h2 - 0.5f) * 26f
            val fall = (time * (11f + 5f * h2) + h * 17f) % 15f
            val y = camera.y + 7.5f - fall
            val len = 0.35f + h * 0.45f
            val alpha = rainAmount * (0.22f + 0.22f * h)
            glColor4f(0.64f, 0.72f, 0.86f, alpha)
            glVertex3f(x, y, z)
            glVertex3f(x - wind.vectorX * len * 0.9f, y + len, z - wind.vectorZ * len * 0.9f)
        }
        glEnd()
        glPopAttrib()
    }
}
