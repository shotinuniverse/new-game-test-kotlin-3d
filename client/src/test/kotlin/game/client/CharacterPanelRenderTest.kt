package game.client

import game.shared.Attribute
import game.shared.CharacterProgress
import java.awt.GraphicsEnvironment
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*

class CharacterPanelRenderTest {
    @Test
    fun `hover reveals skills and spending the last point disables all buttons`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val width = 960
        val height = 640
        val window = glfwCreateWindow(width, height, "Character panel test", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            Ui.init()
            glMatrixMode(GL_PROJECTION)
            glOrtho(0.0, width.toDouble(), height.toDouble(), 0.0, -1.0, 1.0)
            glMatrixMode(GL_MODELVIEW)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)

            var progress = CharacterProgress.START
            val buttons = mutableMapOf<Attribute, Int>()
            val pixel = ByteBuffer.allocateDirect(4)
            fun render(mouseX: Float, mouseY: Float): Int {
                buttons.clear()
                glClear(GL_COLOR_BUFFER_BIT)
                CharacterPanel.draw(progress, 1, width.toFloat(), height.toFloat(), mouseX, mouseY) { x1, y1, x2, y2, attribute, target ->
                    assertTrue(x1 < x2 && y1 < y2)
                    buttons[attribute] = target
                }
                glReadPixels(460, height - 130, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                assertEquals(GL_NO_ERROR, glGetError())
                return pixel.getInt(0)
            }

            val unhovered = render(0f, 0f)
            assertEquals(Attribute.entries.size, buttons.size)
            assertNotEquals(unhovered, render(140f, 200f))
            progress = progress.raise(Attribute.DEXTERITY, 1, buttons.getValue(Attribute.DEXTERITY))!!
            render(140f, 200f)
            assertTrue(buttons.isEmpty())
        } finally {
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
