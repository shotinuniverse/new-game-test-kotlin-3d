package game.client

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.BufferUtils
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.GraphicsEnvironment
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class WoundHudRenderTest {
    @Test
    fun `bleeding remains red at hud size`() {
        assumeTrue(!GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(100, 50, "bleeding icons", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            glViewport(0, 0, 100, 50)
            glMatrixMode(GL_PROJECTION)
            glLoadIdentity()
            glOrtho(0.0, 100.0, 50.0, 0.0, -1.0, 1.0)
            glMatrixMode(GL_MODELVIEW)
            glLoadIdentity()
            glClearColor(0.1f, 0.1f, 0.1f, 1f)
            glClear(GL_COLOR_BUFFER_BIT)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            for ((index, key) in listOf("bleeding-arm", "bleeding-leg").withIndex()) {
                val image = ImageIO.read(File("../server/src/main/resources/static-images/$key.png"))
                Ui.icon(key, image, "", 5f + index * 50f, 5f, 40f)
            }
            glFinish()
            val pixels = BufferUtils.createByteBuffer(100 * 50 * 4)
            glReadPixels(0, 0, 100, 50, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            for (index in 0..1) {
                var redPixels = 0
                for (y in 0 until 50) for (x in (index * 50) until (index * 50 + 50)) {
                    val offset = (y * 100 + x) * 4
                    val red = pixels.get(offset).toInt() and 255
                    val green = pixels.get(offset + 1).toInt() and 255
                    val blue = pixels.get(offset + 2).toInt() and 255
                    if (red > 110 && red > green * 1.5f && red > blue * 1.5f) redPixels++
                }
                assertTrue(redPixels >= 12, "bleeding icon $index has only $redPixels red pixels")
            }
            check(glGetError() == GL_NO_ERROR)
        } finally {
            Ui.dispose()
            HeritagePeople.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
