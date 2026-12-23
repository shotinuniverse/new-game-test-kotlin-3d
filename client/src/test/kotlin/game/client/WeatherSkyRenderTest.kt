package game.client

import game.shared.WorldTime
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Off-screen sky frames for the weather-cycle, sun-occlusion and fixed-horizon regressions. */
class WeatherSkyRenderTest {
    @Test fun weatherAndSunFrames() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val w = 1024
        val h = 576
        val win = glfwCreateWindow(w, h, "weather sky preview", 0, 0)
        check(win != 0L)
        glfwMakeContextCurrent(win)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        val out = File("build/weather-sky").apply { mkdirs() }
        val projection = Matrix4f().perspective(Math.toRadians(65.0).toFloat(), w.toFloat() / h, 0.1f, 200f)
        val terrain = TerrainChunks()
        val lines = mutableListOf<String>()
        try {
            fun render(
                name: String,
                eye: Vector3f,
                look: Vector3f,
                daylight: Float,
                time: Float,
                post: Boolean = true,
            ): BufferedImage {
                val cinematic = post && CinematicPost.begin(w, h)
                glClearColor(0.015f, 0.02f, 0.035f, 1f)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                val vp = Matrix4f(projection).mul(view)
                glMatrixMode(GL_PROJECTION)
                glLoadMatrixf(projection.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW)
                glLoadMatrixf(view.get(FloatArray(16)))
                terrain.draw(eye, time, vp, compileBudget = 0, daylight = daylight)
                if (cinematic) CinematicPost.finish(w, h, daylight, time, null)
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) image.setRGB(x, h - y - 1, data.int ushr 8)
                ImageIO.write(image, "png", File(out, "$name.png"))
                return image
            }

            fun updateSky(hour: Double): Long {
                val millis = (WorldTime.DAY_MILLIS * hour / 24.0).toLong()
                SkyCycle.update(millis)
                return millis
            }

            fun weatherAt(millis: Long): Pair<Float, Float> {
                WeatherCycle.reset()
                WeatherCycle.update(millis, 1f)
                return WeatherCycle.rain to WeatherCycle.cloud
            }

            fun luma(image: BufferedImage, x0: Int = 0, y0: Int = 0, x1: Int = w, y1: Int = h): Double {
                var sum = 0.0
                var count = 0
                for (y in y0 until y1) for (x in x0 until x1) {
                    val rgb = image.getRGB(x, y)
                    sum += 0.2126 * ((rgb shr 16) and 255) +
                        0.7152 * ((rgb shr 8) and 255) +
                        0.0722 * (rgb and 255)
                    count++
                }
                return sum / count
            }

            fun maxLuma(image: BufferedImage, cx: Int, cy: Int, radius: Int): Int {
                var best = 0
                for (y in (cy - radius).coerceAtLeast(0)..(cy + radius).coerceAtMost(h - 1)) {
                    for (x in (cx - radius).coerceAtLeast(0)..(cx + radius).coerceAtMost(w - 1)) {
                        val rgb = image.getRGB(x, y)
                        val l = (0.2126 * ((rgb shr 16) and 255) +
                            0.7152 * ((rgb shr 8) and 255) +
                            0.0722 * (rgb and 255)).roundToInt()
                        if (l > best) best = l
                    }
                }
                return best
            }

            val eye = Vector3f(0f, 2.2f, -7f)
            val horizonLook = Vector3f(eye).fma(20f, Vector3f(-0.38f, 0.10f, -0.925f).normalize())

            // Noon clear: blue zenith, bright readable daylight and a distinct solar disc.
            updateSky(12.0)
            WeatherCycle.setForTest(rain = 0f, wind = 0.12f, cloud = 0.10f, driftX = 3f, driftY = 1f)
            val sunLook = Vector3f(eye).fma(20f, Vector3f(SkyCycle.sunX, SkyCycle.sunY, SkyCycle.sunZ).normalize())
            val clearSun = render("01-noon-clear-sun", eye, sunLook, 1f, 12f)
            val clearHorizon = render("02-noon-clear-horizon", eye, horizonLook, 1f, 12f)

            // Same noon view with different stages of the weather cycle. Cloud cover gathers
            // first, drizzle starts only later, and the solar disc is gone while it rains.
            weatherAt(200_000L)
            val building = render("03-rain-building-20s", eye, sunLook, 1f, 12f)
            val buildingRain = WeatherCycle.rain
            val buildingCloud = WeatherCycle.cloud
            weatherAt(225_000L)
            val rain = render("04-rain-heavy-45s", eye, sunLook, 1f, 12f)
            val heavyRain = WeatherCycle.rain
            val heavyCloud = WeatherCycle.cloud
            weatherAt(315_000L)
            val clearing = render("05-after-rain-clearing-45s", eye, horizonLook, 1f, 12f)
            val clearingCloud = WeatherCycle.cloud

            // Midday is not a moonlit night: the clear dome must stay clearly brighter.
            updateSky(0.0)
            WeatherCycle.setForTest(rain = 0f, wind = 0.12f, cloud = 0.10f, driftX = 3f, driftY = 1f)
            val night = render("06-midnight-clear-up", eye, sunLook, 0f, 12f)
            val clearDayLuma = luma(clearSun, w / 4, h / 8, w * 3 / 4, h * 5 / 8)
            val nightLuma = luma(night, w / 4, h / 8, w * 3 / 4, h * 5 / 8)

            // If the background is anchored to the world (not to sunDir), two different
            // below-horizon sun directions at night must produce pixel-identical frames.
            WeatherCycle.setForTest(rain = 0f, wind = 0f, cloud = 0f)
            SkyCycle.sunX = -0.55f; SkyCycle.sunY = -0.62f; SkyCycle.sunZ = -0.55f
            SkyCycle.moonX = 0f; SkyCycle.moonY = -1f; SkyCycle.moonZ = 0f
            val fixedA = render("07-static-background-sun-a", eye, horizonLook, 0f, 12f, post = false)
            SkyCycle.sunX = 0.55f; SkyCycle.sunY = -0.62f; SkyCycle.sunZ = 0.55f
            val fixedB = render("08-static-background-sun-b", eye, horizonLook, 0f, 12f, post = false)
            var backgroundDiff = 0
            var maxChannelDiff = 0
            var skyBackgroundDiff = 0
            for (y in 0 until h) for (x in 0 until w) {
                val a = fixedA.getRGB(x, y)
                val b = fixedB.getRGB(x, y)
                val dr = kotlin.math.abs(((a shr 16) and 255) - ((b shr 16) and 255))
                val dg = kotlin.math.abs(((a shr 8) and 255) - ((b shr 8) and 255))
                val db = kotlin.math.abs((a and 255) - (b and 255))
                val d = maxOf(dr, dg, db)
                if (d > 0) backgroundDiff++
                if (y < 300 && d > 0) skyBackgroundDiff++
                if (d > maxChannelDiff) maxChannelDiff = d
            }

            val metrics = listOf(
                "noon_clear_sun_luma=${"%.2f".format(clearDayLuma)}",
                "midnight_clear_luma=${"%.2f".format(nightLuma)}",
                "noon_clear_sun_core_max=${maxLuma(clearSun, w / 2, h / 2, 42)}",
                "noon_clear_horizon_luma=${"%.2f".format(luma(clearHorizon))}",
                "rain_building_rain=${"%.3f".format(buildingRain)} cloud=${"%.3f".format(buildingCloud)} core_max=${maxLuma(building, w / 2, h / 2, 42)}",
                "rain_heavy_rain=${"%.3f".format(heavyRain)} cloud=${"%.3f".format(heavyCloud)} core_max=${maxLuma(rain, w / 2, h / 2, 42)} luma=${"%.2f".format(luma(rain))}",
                "clearing_cloud=${"%.3f".format(clearingCloud)} horizon_luma=${"%.2f".format(luma(clearing))}",
                "static_background_sky_diff=$skyBackgroundDiff all_diff_pixels=$backgroundDiff max_channel_diff=$maxChannelDiff",
            )
            lines += metrics
            File(out, "metrics.txt").writeText(lines.joinToString("\n") + "\n")
            println(metrics.joinToString("\n"))

            assertTrue(maxChannelDiff <= 1, "The painted horizon must not move with the sun (only 1-LSB rounding allowed)")
            assertEquals(0, skyBackgroundDiff, "The painted academy and ridges must stay fixed in the sky")
            assertTrue(clearDayLuma > nightLuma * 4 && clearDayLuma > 70.0,
                "A clear noon sky must stay bright instead of turning into night at the zenith")
            assertTrue(maxLuma(clearSun, w / 2, h / 2, 42) > 240, "The unobscured noon sun must read as a disc")
            assertTrue(maxLuma(building, w / 2, h / 2, 42) < 245,
                "The sun must already be wrapped when the rain cloud deck is forming")
            assertTrue(maxLuma(rain, w / 2, h / 2, 42) < 210, "No solar disc may shine through rain clouds")
            assertTrue(buildingCloud > 0.80f && buildingRain < 0.02f, "Clouds gather before the rain")
            assertTrue(heavyRain > 0.5f && heavyCloud > 0.94f, "Rain should be established later in the spell")
            assertTrue(clearingCloud < 0.35f, "The sky should clear after the rain ends")
        } finally {
            WeatherCycle.reset()
            SkyCycle.reset()
            terrain.dispose()
            CinematicPost.dispose()
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
