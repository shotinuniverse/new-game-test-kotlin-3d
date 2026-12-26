package game.client

import game.shared.SkyCycle
import game.shared.Terrain
import game.shared.WeatherKind
import game.shared.WeatherState
import game.shared.WorldTime
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

/** Renders noon/dusk sun shadows and night lantern shadows over the real terrain. */
class ShadowRenderTest {
    @Test fun sunAndLanternShadowsOverTerrain() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 0)
        val w = 800; val h = 450
        val win = glfwCreateWindow(w, h, "shadows", 0, 0); check(win != 0L)
        glfwMakeContextCurrent(win); GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        val out = File("build/shadows").apply { mkdirs() }
        val terrain = TerrainChunks()
        try {
            val proj = Matrix4f().perspective(Math.toRadians(60.0).toFloat(), w.toFloat() / h, 0.1f, 200f)
            val clear = WeatherState(WeatherKind.CLEAR, 0f, 0f, 1f, 1f)
            fun shot(name: String, eye: Vector3f, look: Vector3f, sky: game.shared.SkyState, shadows: Boolean, chars: List<DynamicShadows.Character>): BufferedImage {
                glViewport(0, 0, w, h)
                glClearColor(0f, 0f, 0f, 1f)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                glMatrixMode(GL_PROJECTION); glLoadMatrixf(proj.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                terrain.draw(eye, 3f, Matrix4f(proj).mul(view), compileBudget = 64, sky = sky, weather = clear)
                if (shadows) DynamicShadows.draw(eye, sky, clear, chars)
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) img.setRGB(x, h - y - 1, data.int ushr 8)
                ImageIO.write(img, "png", File(out, "$name.png"))
                return img
            }
            fun diff(a: BufferedImage, b: BufferedImage): Int {
                var n = 0
                for (y in 0 until h step 2) for (x in 0 until w step 2) if (a.getRGB(x, y) != b.getRGB(x, y)) n++
                return n
            }
            val noon = SkyCycle.state(WorldTime.DAY_MILLIS / 2)
            val dusk = SkyCycle.state(WorldTime.DAY_MILLIS * 17 / 24)
            val midnight = SkyCycle.state(0)
            val eye = Vector3f(0f, 8f, 14f)
            val look = Vector3f(0f, 0f, 24f)
            val heroGround = Terrain.walkingHeight(0f, 18f)
            val chars = listOf(DynamicShadows.Character(0f, heroGround, 18f, 0.34f, 1.78f))
            val noonOff = shot("01-noon-off", eye, look, noon, false, chars)
            val noonOn = shot("02-noon-shadows", eye, look, noon, true, chars)
            val duskOn = shot("03-dusk-shadows", eye, look, dusk, true, chars)
            println("SHADOW noonDiff=${diff(noonOff, noonOn)} noonVsDusk=${diff(noonOn, duskOn)}")
            assertTrue(diff(noonOff, noonOn) > 40, "sun shadows must darken terrain pixels")
            assertTrue(diff(noonOn, duskOn) > 40, "low sun must change shadow shape")
            val lampEye = Vector3f(5f, 4.5f, 16f)
            val lampLook = Vector3f(5f, 0.4f, 13f)
            val nightChars = listOf(DynamicShadows.Character(4.3f, Terrain.walkingHeight(4.3f, 13.3f), 13.3f, 0.34f, 1.78f))
            val nightOff = shot("04-night-off", lampEye, lampLook, midnight, false, nightChars)
            val nightOn = shot("05-night-lantern-shadows", lampEye, lampLook, midnight, true, nightChars)
            println("SHADOW nightDiff=${diff(nightOff, nightOn)}")
            assertTrue(diff(nightOff, nightOn) > 20, "lantern shadows must be visible at night")
            val woodsEye = Vector3f(-6f, 2.2f, 1f)
            val woodsLook = Vector3f(-13f, 1f, 6f)
            shot("06-woods-noon", woodsEye, woodsLook, noon, true, emptyList())
            shot("07-woods-dusk", woodsEye, woodsLook, dusk, true, emptyList())
        } finally {
            terrain.dispose()
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
