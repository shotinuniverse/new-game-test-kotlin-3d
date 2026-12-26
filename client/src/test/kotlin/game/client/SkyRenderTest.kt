package game.client

import game.shared.SkyCycle
import game.shared.SkyState
import game.shared.WorldTime
import game.shared.WeatherKind
import game.shared.WeatherState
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

/** Renders the world-anchored celestial bodies at key points of the day and lunar cycle. */
class SkyRenderTest {
    @Test fun sunMoonAndPhases() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 0)
            val w = 800; val h = 450
            val clearWeather = WeatherState(WeatherKind.CLEAR, 0f, 0f, 1f, 1f)
        val win = glfwCreateWindow(w, h, "sky", 0, 0); check(win != 0L)
        glfwMakeContextCurrent(win); GL.createCapabilities()
        val out = File("build/sky").apply { mkdirs() }
        val shaders = LandscapeShaders()
        try {
            val eye = Vector3f(0f, 4f, 0f)
            val proj = Matrix4f().perspective(Math.toRadians(60.0).toFloat(), w.toFloat() / h, 0.1f, 200f)
            fun render(name: String, state: SkyState, dir: FloatArray,
                       weather: WeatherState = clearWeather): BufferedImage {
                glViewport(0, 0, w, h)
                glClearColor(0f, 0f, 0f, 1f)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val look = Vector3f(eye).fma(100f, Vector3f(dir[0], dir[1], dir[2]))
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                glMatrixMode(GL_PROJECTION); glLoadMatrixf(proj.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                glDisable(GL_DEPTH_TEST)
                shaders.use("sky", 3f, eye, state, weather)
                glBegin(GL_QUADS)
                glVertex3f(-1f, -1f, 1f); glVertex3f(1f, -1f, 1f)
                glVertex3f(1f, 1f, 1f); glVertex3f(-1f, 1f, 1f)
                glEnd()
                shaders.end()
                glEnable(GL_DEPTH_TEST)
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) img.setRGB(x, h - y - 1, data.int ushr 8)
                ImageIO.write(img, "png", File(out, "$name.png"))
                return img
            }
            fun dir(state: SkyState, moon: Boolean = false) = if (moon)
                floatArrayOf(state.moonX, state.moonY, state.moonZ)
            else floatArrayOf(state.sunX, state.sunY, state.sunZ)
            fun luminance(img: BufferedImage, x: Int = w / 2, y: Int = h / 2): Int {
                val rgb = img.getRGB(x, y)
                return ((rgb shr 16) and 255) + ((rgb shr 8) and 255) + (rgb and 255)
            }
            val noon = SkyCycle.state(WorldTime.DAY_MILLIS * 12 / 24)
            val noonSun = render("noon-sun", noon, dir(noon))
            val noonAway = render("noon-away-from-sun", noon, floatArrayOf(-noon.sunX, -noon.sunY, -noon.sunZ))
            println("SKY noon center=${luminance(noonSun)} away=${luminance(noonAway)}")
            assertTrue(luminance(noonSun) > 500, "sun disc must be visible at noon (${luminance(noonSun)})")
            assertTrue(luminance(noonAway) < luminance(noonSun) - 150, "sun must move with world direction, not stay centred")

            val dawn = SkyCycle.state(WorldTime.DAY_MILLIS * 6 / 24 + 60_000)
            val dusk = SkyCycle.state(WorldTime.DAY_MILLIS * 18 / 24 - 60_000)
            val dawnSun = render("dawn-sun", dawn, dir(dawn))
            val duskSun = render("dusk-sun", dusk, dir(dusk))
            println("SKY dawn center=${luminance(dawnSun)} dusk center=${luminance(duskSun)}")
            assertTrue(luminance(dawnSun) > 400, "sun must rise in the morning")
            assertTrue(luminance(duskSun) > 400, "sun must set in the evening")

            val full = SkyCycle.state(SkyCycle.FULL_MOON_MILLIS)
            val fullImg = render("midnight-full-moon", full, dir(full, true))
            println("SKY full moon center=${luminance(fullImg)} visible=${full.moonVisible} phase=${full.moonQuarter}")
            assertTrue(full.moonVisible && luminance(fullImg) > 250, "full moon must be visible at midnight")

            val newMoon = SkyCycle.state(0)
            val nightDir = floatArrayOf(0.20f, 1f, 0.10f)
            val newImg = render("midnight-new-moon", newMoon, nightDir)
            println("SKY new moon sky center=${luminance(newImg)} visible=${newMoon.moonVisible}")
            assertTrue(!newMoon.moonVisible)
            assertTrue(luminance(newImg) < luminance(fullImg) - 100, "new moon sky must be dark")
            fun starPixels(img: BufferedImage): Int {
                var count = 0
                for (y in 0 until h step 2) for (x in 0 until w step 2) {
                    val rgb = img.getRGB(x, y)
                    if (((rgb shr 16) and 255) + ((rgb shr 8) and 255) + (rgb and 255) > 150) count++
                }
                return count
            }
            val overcastNight = render("midnight-overcast-stars-hidden", newMoon,
                nightDir, WeatherState(WeatherKind.OVERCAST, 1f, 0f, 0.58f, 0f))
            println("SKY stars clear=${starPixels(newImg)} overcast=${starPixels(overcastNight)}")
            assertTrue(starPixels(newImg) > 8, "a clear night must show stars")
            assertTrue(starPixels(overcastNight) < starPixels(newImg) / 4, "clouds must hide the stars")

            // During the day the moon is suppressed even when it would be above the horizon.
            var afternoonMoon: SkyState? = null
            for (minute in 0 until 30 * 24 * 60) {
                val s = SkyCycle.state(minute * 1000L)
                if (s.sunY > 0.3f && s.moonY > 0.2f && s.moonIllumination > 0.2f) { afternoonMoon = s; break }
            }
            assertNotNull(afternoonMoon, "expected a daytime sky with the moon above the horizon")
            val afternoon = afternoonMoon!!
            val afternoonImg = render("afternoon-no-moon", afternoon, dir(afternoon, true))
            println("SKY afternoon sunY=${afternoon.sunY} moonY=${afternoon.moonY} visible=${afternoon.moonVisible} center=${luminance(afternoonImg)}")
            assertTrue(!afternoon.moonVisible)

            glfwDestroyWindow(win)
        } finally {
            shaders.dispose()
            glfwTerminate()
        }
    }
}
