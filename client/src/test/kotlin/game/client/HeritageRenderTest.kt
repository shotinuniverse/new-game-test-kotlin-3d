package game.client

import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldTime
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue

/** Beauty frames for the Blender-authored high street and the cinematic finishing pass. */
class HeritageRenderTest {
    @Test fun streetDuskAndNight() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val w = 1280
        val h = 720
        val win = glfwCreateWindow(w, h, "heritage preview", 0, 0)
        check(win != 0L)
        glfwMakeContextCurrent(win)
        GL.createCapabilities()
        Ui.init()
        println("POST available=" + GL.getCapabilities().GL_ARB_framebuffer_object)
        glEnable(GL_DEPTH_TEST)
        glClearColor(0.34f, 0.42f, 0.43f, 1f)
        MemoryStack.stackPush().use { stack -> glFogfv(GL_FOG_COLOR, stack.floats(0.34f, 0.42f, 0.43f, 1f)) }
        glFogi(GL_FOG_MODE, GL_LINEAR)
        glFogf(GL_FOG_START, 12f)
        glFogf(GL_FOG_END, 39f)
        val outDir = File("build/heritage").apply { mkdirs() }
        val projection = Matrix4f().perspective(Math.toRadians(65.0).toFloat(), w.toFloat() / h, 0.1f, 200f)
        val terrain = TerrainChunks()
        glMatrixMode(GL_PROJECTION)
        glMatrixMode(GL_MODELVIEW)
        try {
            fun shot(name: String, eye: Vector3f, look: Vector3f, daylight: Float, hero: Boolean,
                     time: Float = 7f, guildAngle: Float = 0f, shadows: Boolean = false): BufferedImage {
                val post = CinematicPost.begin(w, h)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                val vp = Matrix4f(projection).mul(view)
                glMatrixMode(GL_PROJECTION); glLoadMatrixf(projection.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                glDisable(GL_FOG)
                terrain.draw(eye, time, vp, compileBudget = 512, daylight = daylight)
                glEnable(GL_FOG)
                TownRenderer.draw(0f, eye, daylight, floatArrayOf(guildAngle, guildAngle))
                Residents().apply { update(11.0); draw(time) }
                LaboratoryRenderer.draw(game.shared.Laboratory.BRIEFED)
                if (hero) {
                    val px = 0.15f; val pz = 18.6f
                    val player = Player().apply {
                        position.set(px, Terrain.walkingHeight(px, pz), pz)
                        yaw = Math.PI.toFloat()
                        equip(Weapon.SWORD)
                    }
                    // One animation step so the cloak, stance and weapon settle like the live game.
                    player.updateAnimations(0.016f)
                    drawActors(terrain, time, eye, player, emptyList(), emptyList(), emptyList())
                } else terrain.drawWater(time, eye)
                StreetLighting.draw(eye, daylight, time)
                WeatherRenderer.draw(eye, time, WeatherCycle.rain, WeatherCycle.wind, false)
                if (shadows) {
                    DynamicShadows.render(Vector3f(eye.x, 3f, eye.z),
                        Vector3f(SkyCycle.sunX, SkyCycle.sunY, SkyCycle.sunZ),
                        Vector3f(SkyCycle.moonX, SkyCycle.moonY, SkyCycle.moonZ),
                        SkyCycle.moonPhase, daylight, WeatherCycle.sunVisibility()) {
                        TownRenderer.draw(0f, eye, daylight, floatArrayOf(guildAngle, guildAngle))
                        Residents().apply { update(11.0); draw(time) }
                        terrain.draw(eye, time, DynamicShadows.lightViewProjection, compileBudget = 0, daylight = daylight)
                    }
                }
                if (post) CinematicPost.finish(w, h, daylight, time, if (shadows) vp else null)
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) img.setRGB(x, h - y - 1, data.int ushr 8)
                ImageIO.write(img, "png", File(outDir, "$name.png"))
                return img
            }
            // The concept's over-the-shoulder framing: wet street, gas lanterns and tall townhouses.
            val eye = Vector3f(0.55f, 2.05f, 15.2f)
            val look = Vector3f(0.0f, 2.65f, 33.0f)
            shot("01-street-dusk", eye, look, 0.42f, hero = true)
            shot("02-street-night", eye, look, 0.0f, hero = true)
            shot("03-street-day", eye, look, 0.95f, hero = true)
            shot("04-square-dusk", Vector3f(0f, 2.3f, 34.2f), Vector3f(0f, 2.9f, 45f), 0.32f, hero = false)
            shot("05-shop-doors", Vector3f(-1.0f, 2.25f, 34.8f), Vector3f(-9f, 2.35f, 40f), 0.35f, hero = false)
            shot("06-lab-doors", Vector3f(1.0f, 2.25f, 34.8f), Vector3f(9f, 2.35f, 40f), 0.35f, hero = false)
            shot("07-workshop-door", Vector3f(-8.5f, 1.85f, 21.0f), Vector3f(-15f, 1.9f, 24f), 0.35f, hero = false)
            shot("08-shop-open", Vector3f(-5.2f, 1.75f, 36.4f), Vector3f(-9f, 1.55f, 40.2f), 0.35f,
                hero = false, guildAngle = 85f)
            shot("09-lab-door-half", Vector3f(9f, 1.7f, 37.0f), Vector3f(9f, 1.65f, 40.2f), 0.35f,
                hero = false, guildAngle = 40f)
            shot("10-lab-door-side", Vector3f(7.2f, 1.8f, 37.6f), Vector3f(9f, 1.7f, 40.2f), 0.35f,
                hero = false, guildAngle = 40f)
            shot("11-lab-door-open-far", Vector3f(7.4f, 1.9f, 35.6f), Vector3f(9f, 1.75f, 40.2f), 0.35f,
                hero = false, guildAngle = 88f)
            shot("12-lab-sign", Vector3f(9f, 4.08f, 36.8f), Vector3f(9f, 4.08f, 40f), 0.55f, hero = false)
            shot("13-shop-sign", Vector3f(-9f, 4.08f, 36.8f), Vector3f(-9f, 4.08f, 40f), 0.55f, hero = false)
            val moonEye = Vector3f(0f, 2.2f, -0.5f)
            for ((label, dayFraction) in listOf("14-full-moon" to 1.12, "15-half-moon" to 7.12, "16-new-moon" to 5.12)) {
                SkyCycle.update((dayFraction * WorldTime.DAY_MILLIS).toLong())
                val aim = Vector3f(SkyCycle.moonX, SkyCycle.moonY, SkyCycle.moonZ).normalize()
                shot(label, moonEye, Vector3f(moonEye).fma(20f, aim), 0f, hero = false)
            }
            SkyCycle.reset()
            for ((label, millis) in listOf("17-wind" to 135_000L, "18-rain" to 225_000L, "19-clearing" to 315_000L)) {
                WeatherCycle.reset(); WeatherCycle.update(millis, 1f)
                shot(label, eye, look, 0.48f, hero = true)
            }
            WeatherCycle.reset()
            WeatherCycle.setForTest(rain = 0f, wind = 0.12f, cloud = 0.12f, driftX = 4f, driftY = 2f)
            SkyCycle.update((WorldTime.DAY_MILLIS * 10.0 / 24.0).toLong())
            shot("20-shadows-day", eye, look, 1.0f, hero = true, shadows = true)
            shot("21-no-shadows-day", eye, look, 1.0f, hero = true)
            SkyCycle.reset(); WeatherCycle.reset()
        } finally {
            terrain.dispose()
            DynamicShadows.dispose()
            HeritageTown.dispose()
            CinematicPost.dispose()
            HeritagePeople.dispose()
            Ui.dispose()
            ObjModels.dispose()
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
