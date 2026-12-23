package game.client

import game.shared.Outfit
import game.shared.Weapon
import game.shared.Wardrobe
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
import org.junit.jupiter.api.Assumptions.assumeTrue

/** Dressing-room style line-up of the Blender-authored characters and weapons. */
class HeritagePeopleRenderTest {
    @Test fun lineUp() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val w = 1280; val h = 720
        val win = glfwCreateWindow(w, h, "people", 0, 0); check(win != 0L)
        glfwMakeContextCurrent(win); GL.createCapabilities()
        glEnable(GL_DEPTH_TEST); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        val dir = File("build/people").apply { mkdirs() }
        try {
            fun draw(name: String, items: List<Triple<Wardrobe, Weapon?, Float>>, eye: Vector3f, look: Vector3f, fov: Float, spacing: Float) {
                glClearColor(0.075f, 0.085f, 0.105f, 1f)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val proj = Matrix4f().perspective(Math.toRadians(fov.toDouble()).toFloat(), w.toFloat() / h, 0.05f, 40f)
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                glMatrixMode(GL_PROJECTION); glLoadMatrixf(proj.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                items.forEachIndexed { index, (wardrobe, weapon, phase) ->
                    val model = SkeletalModel(); model.wardrobe = wardrobe
                    SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, phase, 0f)
                    if (weapon != null) {
                        SkeletalAnimator.readyWeapon(model, weapon, 1f, false, 0f)
                    }
                    glPushMatrix()
                    glTranslatef((index - (items.size - 1) / 2f) * spacing, 0f, 0f)
                    SkeletalAnimator.draw(model, when (weapon) {
                        Weapon.SWORD -> SwordModel::draw
                        Weapon.PISTOL -> PistolModel::draw
                        else -> null
                    })
                    glPopMatrix()
                }
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) img.setRGB(x, h - y - 1, data.int ushr 8)
                ImageIO.write(img, "png", File(dir, "$name.png"))
            }
            val daily = Wardrobe().select(Outfit.DAILY)
            val armor = Wardrobe().select(Outfit.ARMOR)
            val stealth = Wardrobe().select(Outfit.STEALTH)
            draw("01-three-outfits", listOf(
                Triple(daily, Weapon.SWORD, 0f),
                Triple(armor, Weapon.SWORD, 0.5f),
                Triple(stealth, Weapon.PISTOL, 0.25f),
            ), Vector3f(0.4f, 1.15f, 4.5f), Vector3f(0f, 0.98f, 0f), 40f, 1.22f)
            draw("02-armor-front", listOf(Triple(armor, Weapon.SWORD, 0f)),
                Vector3f(0.35f, 1.15f, 2.8f), Vector3f(0f, 0.95f, 0f), 39f, 0f)
            draw("03-daily-front", listOf(Triple(daily, null, 0.3f)),
                Vector3f(0.35f, 1.15f, 2.8f), Vector3f(0f, 0.95f, 0f), 39f, 0f)
            draw("04-stealth-front", listOf(Triple(stealth, Weapon.PISTOL, 0.2f)),
                Vector3f(0.35f, 1.15f, 2.8f), Vector3f(0f, 0.95f, 0f), 39f, 0f)
            draw("05-hero-face", listOf(Triple(daily, null, 0.3f)),
                Vector3f(0.12f, 1.57f, 0.95f), Vector3f(0f, 1.55f, 0.02f), 24f, 0f)
        } finally {
            HeritagePeople.dispose(); ObjModels.dispose()
            glfwDestroyWindow(win); glfwTerminate()
        }
    }
}
