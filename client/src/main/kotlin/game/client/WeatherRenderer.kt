package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

/** Slanted rain streaks, ground splashes and wetness read by the landscape shaders. */
internal object WeatherRenderer {
    private const val DROPS = 1500
    private const val SPLASHES = 56
    private val seeds = FloatArray(DROPS * 4).also { a ->
        val r = Random(7713)
        for (i in a.indices) a[i] = r.nextFloat()
    }
    private val splash = FloatArray(SPLASHES * 3).also { a ->
        val r = Random(91827)
        for (i in a.indices) a[i] = r.nextFloat()
    }

    private fun fract(v: Float) = v - floor(v)

    fun isSheltered(pos: Vector3f): Boolean {
        if (abs(pos.x) < 3.08f && pos.z in 49.15f..53.0f && pos.y < 6.8f) return true
        for (b in WorldCollision.Building.entries) {
            if (abs(pos.x - b.x) < 3.85f && pos.z > 40.16f && pos.z < 47.85f && pos.y < 4.4f) return true
        }
        return false
    }

    fun draw(camera: Vector3f, time: Float, rain: Float, wind: Float, sheltered: Boolean) {
        if (rain <= 0.015f || sheltered) return
        val count = (DROPS * rain.coerceIn(0f, 1f)).toInt()
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT or GL_LINE_BIT)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_LIGHTING)
        glDisable(GL_FOG)
        glDisable(GL_CULL_FACE)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        glDepthFunc(GL_LEQUAL)
        glLineWidth(1.2f)
        val area = 26f
        val top = camera.y + 9.5f
        val span = 17f
        val slantX = wind * 0.42f
        val slantZ = wind * 0.16f
        glBegin(GL_LINES)
        for (i in 0 until count) {
            val b = i * 4
            val phase = fract(seeds[b + 2] + time * (0.55f + seeds[b + 3] * 0.42f))
            val x = camera.x + (fract(seeds[b] + camera.x * 0.013f + time * wind * 0.075f) - 0.5f) * area
            val z = camera.z + (fract(seeds[b + 1] + camera.z * 0.013f + time * wind * 0.029f) - 0.5f) * area
            val y = top - phase * span
            val len = 0.30f + seeds[b + 3] * 0.44f
            val alpha = (0.13f + 0.15f * rain) * (0.65f + 0.35f * seeds[b + 3])
            glColor4f(0.62f, 0.73f, 0.86f, alpha)
            glVertex3f(x, y, z)
            glVertex3f(x + slantX * len, y + len, z + slantZ * len)
        }
        glEnd()

        if (rain > 0.22f) {
            glLineWidth(1.0f)
            glBegin(GL_LINES)
            for (i in 0 until SPLASHES) {
                val b = i * 3
                val sx = camera.x + (splash[b] - 0.5f) * 22f
                val sz = camera.z + (splash[b + 1] - 0.5f) * 22f
                val gy = Terrain.walkingHeight(sx, sz)
                if (gy < Terrain.WATER_LEVEL) continue
                val phase = fract(time * 2.3f + splash[b + 2])
                if (phase > 0.34f) continue
                val radius = 0.022f + phase * 0.30f
                val alpha = (1f - phase / 0.34f) * 0.30f * rain
                glColor4f(0.72f, 0.82f, 0.92f, alpha)
                glVertex3f(sx - radius, gy + 0.035f, sz)
                glVertex3f(sx + radius, gy + 0.035f, sz)
                glVertex3f(sx, gy + 0.035f, sz - radius)
                glVertex3f(sx, gy + 0.035f, sz + radius)
            }
            glEnd()
        }
        glPopAttrib()
    }
}
