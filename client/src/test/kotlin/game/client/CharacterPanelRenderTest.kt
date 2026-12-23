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
    fun `skill notebook renders illustrations from static images`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val width = 1120
        val height = 700
        val window = glfwCreateWindow(width, height, "Skill notebook test", 0, 0)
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
            val images = listOf("skills-atlas", "skills-revised-atlas").associateWith {
                requireNotNull(ImageIO.read(File("../server/src/main/resources/static-images/$it.png")))
            }
            CharacterPanel.showSkills(true)
            // A missing atlas falls back to the same bundled artwork. Use a transparent
            // atlas as a negative control to check that the supplied pixels are drawn.
            val blank = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
            fun render(withImages: Boolean, progress: CharacterProgress = CharacterProgress.START): Int {
                glClear(GL_COLOR_BUFFER_BIT)
                CharacterPanel.draw(progress, 1, width.toFloat(), height.toFloat(), 0f, 0f,
                    image = { if (withImages) images[it] else blank }) { _, _, _, _, _, _ -> }
                val pixels = ByteBuffer.allocateDirect(width * height * 4)
                glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                assertEquals(GL_NO_ERROR, glGetError())
                pixels.rewind()
                val bytes = ByteArray(pixels.remaining())
                pixels.get(bytes)
                if (withImages) {
                    val picture = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                    for (row in 0 until height) for (column in 0 until width) {
                        val at = ((height - 1 - row) * width + column) * 4
                        picture.setRGB(column, row, ((bytes[at].toInt() and 255) shl 16) or
                            ((bytes[at + 1].toInt() and 255) shl 8) or (bytes[at + 2].toInt() and 255))
                    }
                    val level = progress.skillLevel(game.shared.Skill.ONE_HANDED)
                    val suffix = if (level == 0) "" else "-$level"
                    ImageIO.write(picture, "png", File("build/skills-notebook$suffix.png"))
                }
                return bytes.contentHashCode()
            }
            assertNotEquals(render(false), render(true))
            var progress = CharacterProgress.START
            for (strength in 2..9) progress = progress.raise(game.shared.Attribute.STRENGTH, 10, strength)!!
            val sword = game.shared.Skill.ONE_HANDED
            val entries = mutableSetOf(sword.description(progress))
            repeat(4) {
                progress = progress.practice(sword, 100)
                entries.add(sword.description(progress))
                render(true, progress)
            }
            assertEquals(5, entries.size)
        } finally {
            CharacterPanel.showSkills(false)
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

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
            HeritagePeople.dispose()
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
