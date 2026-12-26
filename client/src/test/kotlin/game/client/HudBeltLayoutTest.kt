package game.client

import game.shared.Wounds
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.BufferUtils
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HudBeltLayoutTest {
    @Test fun beltUsesAvailableWidthWithoutClipping() {
        assertEquals(.85f, HudBelt.scaleFor(1920f))
        for (width in listOf(800f, 1280f, 1920f)) {
            assertTrue(1600f * HudBelt.scaleFor(width) <= width - 19f)
        }
        assertTrue(55f * HudBelt.scaleFor(1920f) >= 45f)
    }

    @Test fun twelveStatusPositionsFitBesideVitals() {
        val positions = (0 until HudBelt.STATUS_COUNT).map(HudBelt::statusPosition)
        assertEquals(12, positions.size)
        assertEquals(listOf(25f, 86f), positions.map { it.second }.distinct())
        positions.chunked(6).forEach { row ->
            assertEquals(6, row.size)
            assertTrue(row.first().first >= 80f)
            assertTrue(row.last().first + 55f < 470f)
            assertTrue(row.zipWithNext().all { (a, b) -> b.first - a.first >= 55f })
        }
    }

    @Test fun beltWithWoundsRendersAtDesktopAndSmallWidths() {
        assumeTrue(!GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(1920, 300, "belt layout", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            Ui.init()
            val images = mutableMapOf<String, BufferedImage>()
            fun image(key: String): BufferedImage? = images[key] ?: run {
                val file = File("../server/src/main/resources/static-images/$key.png")
                    .takeIf { it.isFile } ?: File("src/main/resources/interface/$key.png").takeIf { it.isFile }
                file?.let { ImageIO.read(it).also { bitmap -> images[key] = bitmap } }
            }
            val art = InventoryArt(::image)
            val player = Player().apply { wounds = Wounds(armSeconds = 30f, legBleedSeconds = 30f) }
            for (width in listOf(1920, 800)) {
                val height = 300
                glViewport(0, 0, width, height)
                glMatrixMode(GL_PROJECTION)
                glLoadIdentity()
                glOrtho(0.0, width.toDouble(), height.toDouble(), 0.0, -1.0, 1.0)
                glMatrixMode(GL_MODELVIEW)
                glLoadIdentity()
                glClearColor(0f, 0f, 0f, 1f)
                glClear(GL_COLOR_BUFFER_BIT)
                glEnable(GL_BLEND)
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                HudBelt.draw(width.toFloat(), height.toFloat(), player, QuickBelt(), art,
                    { ((it + 1) % 10).toString() }, 100, 100, ::image)
                assertEquals(GL_NO_ERROR, glGetError())
                val pixels = BufferUtils.createByteBuffer(width * height * 4)
                glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                val result = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until height) for (x in 0 until width) {
                    val red = pixels.get().toInt() and 255
                    val green = pixels.get().toInt() and 255
                    val blue = pixels.get().toInt() and 255
                    pixels.get()
                    result.setRGB(x, height - y - 1, (red shl 16) or (green shl 8) or blue)
                }
                ImageIO.write(result, "png", File("build/hud-belt-layout-$width.png"))
                assertTrue(result.getRGB(35, (height - 65 * HudBelt.scaleFor(width.toFloat())).toInt()) != 0xff000000.toInt())
            }
        } finally {
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
