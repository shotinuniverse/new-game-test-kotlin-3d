package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class WoundPulseRenderTest {
    @Test
    fun woundedArmFlushTurnsTheSwordArmRed() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val width = 640
        val height = 480
        val window = glfwCreateWindow(width, height, "wound pulse", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        glClearColor(0.18f, 0.22f, 0.16f, 1f)
        glMatrixMode(GL_PROJECTION)
        val projection = Matrix4f().perspective(Math.toRadians(50.0).toFloat(), width.toFloat() / height, 0.1f, 40f)
        glLoadMatrixf(projection.get(FloatArray(16)))
        glMatrixMode(GL_MODELVIEW)
        try {
            val rest = Player().apply { position.set(0f, 0f, 0f); onGround = true }
            val flushed = Player().apply { position.set(0f, 0f, 0f); onGround = true }
            flushed.pulseWoundedArm()
            flushed.updateAnimations(0.12f)
            val eye = Vector3f(1.35f, 1.08f, 0.18f)
            val look = Vector3f(0.18f, 0.92f, 0f)
            val restImage = draw(width, height, rest, eye, look)
            val flushImage = draw(width, height, flushed, eye, look)
            File("build/wound-miss-fx").mkdirs()
            ImageIO.write(restImage, "png", File("build/wound-miss-fx/arm-rest.png"))
            ImageIO.write(flushImage, "png", File("build/wound-miss-fx/arm-flush.png"))

            var restRed = 0
            var flushRed = 0
            var changed = 0
            for (y in 0 until height) for (x in 0 until width) {
                val before = Color(restImage.getRGB(x, y))
                val after = Color(flushImage.getRGB(x, y))
                if (before.rgb == after.rgb) continue
                changed++
                if (before.red > before.green + 8 && before.red > before.blue + 8) restRed++
                if (after.red > after.green + 18 && after.red > after.blue + 18) flushRed++
            }
            assertTrue(changed > 80, "arm flush changed only $changed pixels")
            assertTrue(flushRed > restRed + 40, "flushed arm red pixels $flushRed vs rest $restRed")
        } finally {
            HeritagePeople.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    private fun draw(width: Int, height: Int, hero: Player, eye: Vector3f, look: Vector3f): BufferedImage {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
        glLoadMatrixf(view.get(FloatArray(16)))
        hero.drawBody()
        check(glGetError() == GL_NO_ERROR)
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) for (x in 0 until width) image.setRGB(x, height - y - 1, pixels.int ushr 8)
        return image
    }
}
