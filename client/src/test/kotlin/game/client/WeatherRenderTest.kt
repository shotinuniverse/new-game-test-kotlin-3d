package game.client

import game.shared.SkyCycle
import game.shared.WeatherCycle
import game.shared.WeatherKind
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

/** Visual acceptance shots for the weather states and their smoothed transitions. */
class WeatherRenderTest {
    @Test fun weatherStatesAndTransitions() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 0)
        val w = 800; val h = 450
        val win = glfwCreateWindow(w, h, "weather", 0, 0); check(win != 0L)
        glfwMakeContextCurrent(win); GL.createCapabilities()
        val out = File("build/weather").apply { mkdirs() }
        val shaders = LandscapeShaders()
        try {
            val eye = Vector3f(0f, 4f, 0f)
            val proj = Matrix4f().perspective(Math.toRadians(60.0).toFloat(), w.toFloat() / h, 0.1f, 200f)
            val noon = SkyCycle.state(WorldTime.DAY_MILLIS * 12 / 24)
            val sunDir = floatArrayOf(noon.sunX, noon.sunY, noon.sunZ)
            fun epochFor(kind: WeatherKind): Long =
                (0L until WeatherCycle.CYCLE_EPOCHS).first { WeatherCycle.kindAt(it) == kind }
            fun settled(kind: WeatherKind) =
                WeatherCycle.state(epochFor(kind) * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS)
            fun render(name: String, weather: game.shared.WeatherState): BufferedImage {
                glViewport(0, 0, w, h)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val look = Vector3f(eye).fma(100f, Vector3f(sunDir[0], sunDir[1], sunDir[2]))
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                glMatrixMode(GL_PROJECTION); glLoadMatrixf(proj.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                glDisable(GL_DEPTH_TEST)
                shaders.use("sky", 3f, eye, noon, weather)
                glBegin(GL_QUADS)
                glVertex3f(-1f, -1f, 1f); glVertex3f(1f, -1f, 1f)
                glVertex3f(1f, 1f, 1f); glVertex3f(-1f, 1f, 1f)
                glEnd()
                shaders.end()
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) img.setRGB(x, h - y - 1, data.int ushr 8)
                ImageIO.write(img, "png", File(out, "$name.png"))
                return img
            }
            fun mean(img: BufferedImage): Double {
                var sum = 0.0
                for (y in 0 until h step 3) for (x in 0 until w step 3) {
                    val rgb = img.getRGB(x, y)
                    sum += ((rgb shr 16) and 255) + ((rgb shr 8) and 255) + (rgb and 255)
                }
                return sum / (3.0 * (h / 3) * (w / 3))
            }
            fun center(img: BufferedImage): Int {
                val rgb = img.getRGB(w / 2, h / 2)
                return ((rgb shr 16) and 255) + ((rgb shr 8) and 255) + (rgb and 255)
            }
            val clear = settled(WeatherKind.CLEAR)
            val cloudy = settled(WeatherKind.CLOUDY)
            val overcast = settled(WeatherKind.OVERCAST)
            val rain = settled(WeatherKind.RAIN)
            val images = mapOf(
                "01-clear" to render("01-clear", clear),
                "02-cloudy" to render("02-cloudy", cloudy),
                "03-overcast" to render("03-overcast", overcast),
                "04-rain" to render("04-rain", rain),
            )
            for ((k, img) in images) println("WEATHER $k mean=${"%.1f".format(mean(img))} center=${center(img)}")
            println("WEATHER values clear=${clear.cloudCover}/${clear.brightness}/${clear.sunVisibility} " +
                "cloudy=${cloudy.cloudCover}/${cloudy.brightness}/${cloudy.sunVisibility} " +
                "overcast=${overcast.cloudCover}/${overcast.brightness}/${overcast.sunVisibility} " +
                "rain=${rain.cloudCover}/${rain.rainAmount}/${rain.brightness}/${rain.sunVisibility}")
            assertTrue(clear.cloudCover < 0.001f)
            assertTrue(center(images.getValue("01-clear")) > 450, "clear noon must show the bright sun in its clouds-free sky")
            assertTrue(overcast.sunVisibility < 0.001f && center(images.getValue("03-overcast")) < center(images.getValue("01-clear")) - 200,
                "overcast must hide the sun disc")
            assertTrue(mean(images.getValue("03-overcast")) > 20.0, "overcast stays daytime, not black")
            assertTrue(mean(images.getValue("04-rain")) < mean(images.getValue("03-overcast")) + 2.0)
            assertTrue(center(images.getValue("02-cloudy")) > mean(images.getValue("02-cloudy")) * 0.9,
                "cloudy noon may let the sun show through a gap")

            // A CLEAR -> CLOUDY epoch starts without clouds and accumulates them smoothly.
            val clearEpoch = (1L until WeatherCycle.CYCLE_EPOCHS).first {
                WeatherCycle.kindAt(it) == WeatherKind.CLEAR && WeatherCycle.kindAt(it - 1) != WeatherKind.CLEAR
            }
            val clearStart = WeatherCycle.state(clearEpoch * WeatherCycle.PERIOD_MILLIS)
            val clearEnd = WeatherCycle.state(clearEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS)
            val c0 = render("05-transition-start", clearStart)
            val c1 = render("06-transition-end", clearEnd)
            assertTrue(mean(c0) != mean(c1) || Math.abs(center(c0) - center(c1)) > 20, "cloud transition must change the sky")

            // OVERCAST -> RAIN keeps cloudCover=1 while rainAmount ramps from 0 to 1.
            val rainEpoch = (0L until WeatherCycle.CYCLE_EPOCHS).first {
                WeatherCycle.kindAt(it) == WeatherKind.RAIN && WeatherCycle.kindAt(it - 1) == WeatherKind.OVERCAST
            }
            val rainStart = WeatherCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS)
            val rainMid = WeatherCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS / 2)
            val rainEnd = WeatherCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS)
            assertTrue(rainStart.cloudCover > 0.99f && rainMid.rainAmount in 0.05f..0.95f && rainEnd.rainAmount > 0.99f)
            render("07-rain-transition-start", rainStart)
            render("08-rain-transition-end", rainEnd)
            glfwDestroyWindow(win)
        } finally {
            shaders.dispose()
            glfwTerminate()
        }
    }
}
