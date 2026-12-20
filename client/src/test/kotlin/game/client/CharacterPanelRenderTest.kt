package game.client

import game.shared.Attribute
import game.shared.CharacterProgress
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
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
            val pixels = ByteBuffer.allocateDirect(400 * 330 * 4)
            fun render(mouseX: Float, mouseY: Float): Int {
                buttons.clear()
                glClear(GL_COLOR_BUFFER_BIT)
                CharacterPanel.draw(progress, 1, width.toFloat(), height.toFloat(), mouseX, mouseY) { x1, y1, x2, y2, attribute, target ->
                    assertTrue(x1 < x2 && y1 < y2)
                    buttons[attribute] = target
                }
                pixels.clear()
                glReadPixels(500, height - 470, 400, 330, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                assertEquals(GL_NO_ERROR, glGetError())
                val copy = ByteArray(pixels.capacity())
                pixels.rewind()
                pixels.get(copy)
                return copy.contentHashCode()
            }

            val unhovered = render(0f, 0f)
            val screen = ByteBuffer.allocateDirect(width * height * 4)
            glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, screen)
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            screen.rewind()
            for (y in 0 until height) for (x in 0 until width) image.setRGB(x, height - y - 1, screen.int ushr 8)
            ImageIO.write(image, "png", File("build/attributes.png"))
            assertEquals(Attribute.entries.size, buttons.size)
            assertNotEquals(unhovered, render(140f, 260f))
            val illustrations = (0 until 6).map { index -> render(140f, 175f + index * 63.5f) }
            assertEquals(6, illustrations.distinct().size, "Each attribute should render its own illustration")
            progress = progress.raise(Attribute.DEXTERITY, 1, buttons.getValue(Attribute.DEXTERITY))!!
            render(140f, 200f)
            assertTrue(buttons.isEmpty())
        } finally {
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test
    fun `notebook illustrations have transparent backgrounds`() {
        val names = listOf("strength", "dexterity", "intelligence", "enlightenment", "charisma", "arcane",
            "attribute-icons", "brewing")
        for (name in names) {
            val image = requireNotNull(javaClass.getResourceAsStream("/interface/transparent-$name.png"))
                .use { ImageIO.read(it) }
            assertTrue(image.colorModel.hasAlpha(), name)
            assertEquals(0, image.getRGB(0, 0) ushr 24, name)
        }
    }
}
