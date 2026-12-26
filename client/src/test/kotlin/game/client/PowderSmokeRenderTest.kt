package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.Flintlock
import game.shared.Weapon
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Hidden-window previews for the gunpowder smoke. Images are written to build/powder-smoke. */
class PowderSmokeRenderTest {
    private val width = 1024
    private val height = 576
    private val previews = File("build/powder-smoke").apply { mkdirs() }
    private val projection = Matrix4f().perspective(1.134f, width.toFloat() / height, 0.1f, 200f)

    private fun pixels(): BufferedImage {
        val data = ByteBuffer.allocateDirect(width * height * 4)
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, data)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) for (x in 0 until width) image.setRGB(x, height - y - 1, data.int ushr 8)
        return image
    }

    private fun save(name: String, image: BufferedImage) {
        ImageIO.write(image, "png", File(previews, name))
    }

    private fun difference(a: BufferedImage, b: BufferedImage): Int {
        var changed = 0
        for (y in 0 until height) for (x in 0 until width) {
            if (a.getRGB(x, y) != b.getRGB(x, y)) changed++
        }
        return changed
    }

    @Test
    fun `near, third person, NPC, night and multiple shot previews render`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val window = glfwCreateWindow(width, height, "powder smoke preview", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        val terrain = TerrainChunks()
        try {
        val hero = Player().apply {
            position.set(-2f, 0f, -7f)
            yaw = 0f
            equip(Weapon.PISTOL)
            updateAnimations(1f)
            shotAnimation()
        }
        val eye = Vector3f(0f, 2.64f, -4f)
        val look = Vector3f(-2f, 1.76f, -7f)
        val muzzle = Flintlock.muzzle(hero.feet())

        fun shot(id: Long, point: game.shared.ShotPoint = muzzle) =
            CombatEvent(id, CombatKind.SHOT, 0, point.x, point.y, point.z)

        fun render(name: String, eye: Vector3f, look: Vector3f, feedback: BattleFeedback,
                   daylight: Float = 1f, enemy: CombatEntity? = null): BufferedImage {
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(projection.get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glLoadMatrixf(view.get(FloatArray(16)))
            terrain.draw(eye, 5f, Matrix4f(projection).mul(view), compileBudget = 64)
            assertEquals(GL_NO_ERROR, glGetError(), "$name / terrain")
            drawActors(terrain, 5f, eye, hero, emptyList(),
                if (enemy == null) emptyList() else listOf(enemy), emptyList())
            assertEquals(GL_NO_ERROR, glGetError(), "$name / actors")
            feedback.draw(eye, daylight)
            StreetLighting.draw(eye, daylight, 5f)
            feedback.drawVeil(eye, daylight)
            if (daylight < 1f) {
                // The game darkens the final world frame, not the UI, with the same night veil.
                glMatrixMode(GL_PROJECTION)
                glPushMatrix()
                glLoadIdentity()
                glOrtho(0.0, width.toDouble(), height.toDouble(), 0.0, -1.0, 1.0)
                glMatrixMode(GL_MODELVIEW)
                glPushMatrix()
                glLoadIdentity()
                glDisable(GL_DEPTH_TEST)
                glEnable(GL_BLEND)
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                glColor4f(0.025f, 0.035f, 0.085f, (1f - daylight) * 0.60f)
                glBegin(GL_QUADS)
                glVertex2f(0f, 0f)
                glVertex2f(width.toFloat(), 0f)
                glVertex2f(width.toFloat(), height.toFloat())
                glVertex2f(0f, height.toFloat())
                glEnd()
                glDisable(GL_BLEND)
                glEnable(GL_DEPTH_TEST)
                glMatrixMode(GL_PROJECTION)
                glPopMatrix()
                glMatrixMode(GL_MODELVIEW)
                glPopMatrix()
            }
            assertEquals(0, glGetError())
            val image = pixels()
            save(name, image)
            return image
        }

        val baselineFeedback = BattleFeedback()
        val baseline = render("00-third-person-baseline.png", eye, look, baselineFeedback)
        baselineFeedback.dispose()

        val burstFeedback = BattleFeedback()
        burstFeedback.record(shot(1))
        burstFeedback.update(0.08f)
        val burst = render("01-muzzle-burst-day.png", eye, look, burstFeedback)
        burstFeedback.dispose()

        val thirdFeedback = BattleFeedback()
        thirdFeedback.record(shot(2))
        thirdFeedback.update(0.35f)
        val third = render("02-third-person-day.png", eye, look, thirdFeedback)
        assertTrue(difference(baseline, burst) > 100, "The muzzle flash and first smoke must be visible")
        assertTrue(difference(baseline, third) > 1000, "The cloud must read from third person")
        thirdFeedback.update(0.85f)
        val drifting = render("03-third-person-day-1.2s.png", eye, look, thirdFeedback)
        assertTrue(difference(baseline, drifting) > 100)
        thirdFeedback.dispose()

        val nearFeedback = BattleFeedback()
        nearFeedback.record(shot(3))
        nearFeedback.update(0.55f)
        val nearEye = Vector3f(muzzle.x + 0.2f, muzzle.y + 0.3f, muzzle.z + 0.35f)
        assertTrue(nearFeedback.obscuration(nearEye) > 0.05f, "Smoke around the eye must obscure the view")
        render("04-near-inside-cloud.png", nearEye, Vector3f(muzzle.x, muzzle.y, muzzle.z), nearFeedback)
        nearFeedback.dispose()

        val nightFeedback = BattleFeedback()
        nightFeedback.record(shot(4))
        nightFeedback.update(0.35f)
        render("05-third-person-night.png", eye, look, nightFeedback, daylight = 0.05f)
        nightFeedback.dispose()

        val npc = CombatEntity().apply {
            spawn(Flintlock.bandit)
            position.set(1.5f, 0f, -7f)
            hp = maxHp
        }
        val npcAction = npc.actArmed(0.01f, hero, 20f, 0L)
        assertEquals(game.shared.BanditArms.Action.WAIT, npcAction)
        val npcFeedback = BattleFeedback()
        npcFeedback.record(shot(5, Flintlock.muzzle(npc.feet())))
        npcFeedback.update(0.35f)
        val npcBaselineFeedback = BattleFeedback()
        val npcBefore = render("06-npc-before.png", eye, look, npcBaselineFeedback, enemy = npc)
        npcBaselineFeedback.dispose()
        val npcAfter = render("07-npc-shot.png", eye, look, npcFeedback, enemy = npc)
        assertTrue(difference(npcBefore, npcAfter) > 1000, "A bandit shot must leave smoke at its muzzle")
        npcFeedback.dispose()

        val many = BattleFeedback()
        for (i in 0 until 12) {
            val x = -7f + (i % 6) * 2.1f
            val z = -5f - (i / 6) * 2.4f
            many.record(CombatEvent(100L + i, CombatKind.SHOT, 0, x, 1.25f, z))
        }
        many.update(0.28f)
        render("08-many-shots-day.png", Vector3f(0f, 2.64f, -3.5f),
            Vector3f(-0.5f, 1.5f, -7f), many, daylight = 0.85f)

        many.dispose()
        } finally {
            terrain.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test
    fun `opaque wall hides smoke and a crowded volley renders in bounded time`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 0)
        val window = glfwCreateWindow(width, height, "powder smoke depth test", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        val eye = Vector3f(0f, 1.2f, 2f)
        val view = Matrix4f().lookAt(eye, Vector3f(0f, 1.2f, -4f), Vector3f(0f, 1f, 0f))
        fun begin() {
            glClearColor(0.02f, 0.025f, 0.035f, 1f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(projection.get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glLoadMatrixf(view.get(FloatArray(16)))
            glDisable(GL_BLEND)
            glDisable(GL_TEXTURE_2D)
            glDepthMask(true)
            glDepthFunc(GL_LEQUAL)
            glEnable(GL_DEPTH_TEST)
        }
        fun wall() {
            glColor3f(0.34f, 0.23f, 0.17f)
            glBegin(GL_QUADS)
            glVertex3f(-10f, -10f, -2f)
            glVertex3f(10f, -10f, -2f)
            glVertex3f(10f, 10f, -2f)
            glVertex3f(-10f, 10f, -2f)
            glEnd()
        }
        try {
            begin()
            wall()
            val wallOnly = pixels()

            val behind = BattleFeedback()
            behind.record(CombatEvent(1, CombatKind.SHOT, 0, 0f, 1.3f, -5f))
            behind.update(0.35f)
            begin()
            wall()
            behind.draw(eye, 1f)
            behind.drawVeil(eye, 1f)
            assertEquals(0, glGetError())
            assertEquals(difference(wallOnly, pixels()), 0, "Smoke behind an opaque wall must stay hidden")
            behind.dispose()

            val inFront = BattleFeedback()
            inFront.record(CombatEvent(2, CombatKind.SHOT, 0, 0f, 1.25f, 0.3f))
            inFront.update(0.3f)
            begin()
            wall()
            inFront.draw(eye, 1f)
            assertTrue(difference(wallOnly, pixels()) > 1000, "Smoke in front of the wall must be visible")
            begin()
            wall()
            inFront.dispose()

            val volley = BattleFeedback()
            repeat(40) { i ->
                volley.record(CombatEvent(1000L + i, CombatKind.SHOT, 0,
                    -7f + (i % 8) * 2f, 1.2f + (i / 8) * 0.15f, -2f - (i % 5) * 1.6f))
            }
            volley.update(0.4f)
            assertEquals(32 * PowderSmoke.PUFF_COUNT, volley.orderedSmoke(eye).size)
            val durations = DoubleArray(40) {
                begin()
                val started = System.nanoTime()
                volley.draw(eye, 0.2f)
                volley.drawVeil(eye, 0.2f)
                glFinish()
                (System.nanoTime() - started) / 1e6
            }
            assertEquals(0, glGetError())
            val steady = durations.drop(10).sorted()
            val average = steady.average()
            val p95 = steady[(steady.lastIndex * 0.95).toInt()]
            File(previews, "volley-timing.txt").writeText(
                "1024x576, 32 active shots / ${32 * PowderSmoke.PUFF_COUNT} lobes, no swap or world\n" +
                    "average_ms=$average p95_ms=$p95\n")
            assertTrue(p95 < 100.0, "32 smoke clouds made a frame too slow: p95=$p95 ms")
            volley.dispose()
        } finally {
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
