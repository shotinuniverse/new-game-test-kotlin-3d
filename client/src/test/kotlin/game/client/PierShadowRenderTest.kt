package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class PierShadowRenderTest {
    @Test fun shadowDoesNotCutAHoleInThePier() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val width = 1142
        val height = 860
        val window = glfwCreateWindow(width, height, "pier shadow", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION)
        val projection = Matrix4f().perspective(Math.toRadians(65.0).toFloat(), width.toFloat() / height, 0.1f, 200f)
        glLoadMatrixf(projection.get(FloatArray(16)))
        glMatrixMode(GL_MODELVIEW)
        val terrain = TerrainChunks()
        try {
            val hero = Player().apply { position.set(-3f, 0.12f, -12f); onGround = true }
            val eye = Vector3f(-3f, 5f, -9.7f)
            val look = Vector3f(-3f, 0.12f, -12f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 0f, -1f))
            glLoadMatrixf(view.get(FloatArray(16)))
            // Same order as the game: ground, actors, then water. The pier belongs to
            // the ground pass so the actor shadow cannot leave a hole in the deck.
            terrain.draw(eye, 5f, Matrix4f(projection).mul(view), compileBudget = 64)
            assertEquals(GL_NO_ERROR, glGetError(), "Pier terrain")
            hero.drawBody()
            assertEquals(GL_NO_ERROR, glGetError(), "Pier character")
            terrain.drawWater(5f, eye)
            assertEquals(GL_NO_ERROR, glGetError(), "Pier water")

            val pixels = ByteBuffer.allocateDirect(width * height * 4)
            glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until height) for (x in 0 until width) image.setRGB(x, height - y - 1, pixels.int ushr 8)

            // These points were inside the old square shadow, outside the model itself.
            // Before the fix they showed the terrain behind the pier; now the deck stays
            // intact and the soft shadow only darkens the wood.
            for ((x, y) in listOf(540 to 440, 600 to 440)) {
                val color = java.awt.Color(image.getRGB(x, y))
                assertTrue(color.red > 70 && color.red > color.green && color.green > color.blue,
                    "Deck at ($x,$y) is hidden by the shadow: $color")
            }
        } finally {
            terrain.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
