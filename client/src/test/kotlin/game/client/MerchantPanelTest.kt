package game.client

import game.shared.GameItems
import game.shared.InventoryEntry
import game.shared.ShopEntry
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MerchantPanelTest {
    @Test fun rendersPagesAndRegistersActions() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(1100, 700, "merchant preview", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            Ui.init()
            glMatrixMode(GL_PROJECTION)
            glLoadIdentity()
            glOrtho(0.0, 1100.0, 700.0, 0.0, -1.0, 1.0)
            glMatrixMode(GL_MODELVIEW)
            glLoadIdentity()
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            val controls = mutableListOf<Triple<Float, Float, () -> Unit>>()
            var bought = -1
            var sold = -1L
            var repaired = -1L
            for (page in 0..2) {
                controls.clear()
                glClear(GL_COLOR_BUFFER_BIT)
                MerchantPanel.draw(1100f, 700f, 223, page, if (page == 2) 2 else 0, 0, 0,
                    listOf(ShopEntry(1, GameItems.SWORD, "Меч", 150)),
                    listOf(InventoryEntry(42, 1, 30)), 49, 100, null,
                    control = { x1, y1, _, _, action -> controls += Triple(x1, y1, action) },
                    page = {}, select = {}, offsetChange = {}, bagOffsetChange = {}, buy = { bought = it },
                    sell = { sold = it }, repairItem = { repaired = it }, repairGear = {}, close = {})
                assertEquals(GL_NO_ERROR, glGetError())
                fun click(x: Float, y: Float) = controls.first { (left, top) ->
                    kotlin.math.abs(left - x) < 2f && kotlin.math.abs(top - y) < 2f
                }.third()
                val scale = minOf((1100f - 24f) / 1100f, (700f - 24f) / 700f, 1.35f)
                val ox = (1100f - 1100f * scale) / 2f
                val oy = (700f - 700f * scale) / 2f
                when (page) {
                    1 -> { click(ox + 58f * scale, oy + 145f * scale); click(ox + 605f * scale, oy + 145f * scale) }
                    2 -> click(ox + 605f * scale, oy + 430f * scale)
                }
                val pixels = ByteBuffer.allocateDirect(1100 * 700 * 4)
                glReadPixels(0, 0, 1100, 700, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                val image = BufferedImage(1100, 700, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until 700) for (x in 0 until 1100) image.setRGB(x, 699 - y, pixels.int ushr 8)
                ImageIO.write(image, "png", File("build/merchant-$page.png"))
                assertTrue(controls.isNotEmpty())
            }
            assertEquals(0, bought)
            assertEquals(42L, sold)
            assertEquals(42L, repaired)

            // A depleted last page must still show the remaining item and sell that instance.
            controls.clear()
            sold = -1
            val scale = minOf((1100f - 24f) / 1100f, (700f - 24f) / 700f, 1.35f)
            val ox = (1100f - 1100f * scale) / 2f
            val oy = (700f - 700f * scale) / 2f
            MerchantPanel.draw(1100f, 700f, 0, 1, 0, 0, 7,
                listOf(ShopEntry(1, GameItems.SWORD, "Меч", 150)),
                listOf(InventoryEntry(77, 1, 30)), 49, 100, null,
                control = { x1, y1, _, _, action -> controls += Triple(x1, y1, action) },
                page = {}, select = {}, offsetChange = {}, bagOffsetChange = {}, buy = {},
                sell = { sold = it }, repairItem = {}, repairGear = {}, close = {})
            controls.first { (x, y) ->
                kotlin.math.abs(x - (ox + 605f * scale)) < 2f &&
                    kotlin.math.abs(y - (oy + 145f * scale)) < 2f
            }.third()
            assertEquals(77L, sold)

            // A repair cannot be submitted if the player cannot afford it.
            controls.clear()
            MerchantPanel.draw(1100f, 700f, 0, 2, 2, 0, 0,
                listOf(ShopEntry(1, GameItems.SWORD, "Меч", 150)),
                listOf(InventoryEntry(42, 1, 30)), 49, 100, null,
                control = { x1, y1, _, _, action -> controls += Triple(x1, y1, action) },
                page = {}, select = {}, offsetChange = {}, bagOffsetChange = {}, buy = {},
                sell = {}, repairItem = {}, repairGear = {}, close = {})
            assertTrue(controls.none { (x, y) ->
                kotlin.math.abs(x - (ox + 605f * scale)) < 2f &&
                    kotlin.math.abs(y - (oy + 430f * scale)) < 2f
            })

            fun dialogPixels(mouseX: Float, mouseY: Float): ByteBuffer {
                glClear(GL_COLOR_BUFFER_BIT)
                MerchantPanel.draw(1100f, 700f, 0, 0, 0, 0, 0,
                    emptyList(), emptyList(), 100, 100, null,
                    control = { _, _, _, _, _ -> }, page = {}, select = {}, offsetChange = {},
                    bagOffsetChange = {}, buy = {}, sell = {}, repairItem = {}, repairGear = {}, close = {},
                    cursorX = mouseX, cursorY = mouseY)
                val pixels = ByteBuffer.allocateDirect(1100 * 700 * 4)
                glReadPixels(0, 0, 1100, 700, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                return pixels
            }
            val idle = dialogPixels(0f, 0f)
            val hovered = dialogPixels(ox + 620f * scale, oy + 200f * scale)
            val startX = (ox + 614f * scale).toInt()
            val endX = (ox + 755f * scale).toInt()
            val startY = (oy + 222f * scale).toInt()
            val endY = (oy + 228f * scale).toInt()
            var changed = 0
            for (y in startY..endY) for (x in startX..endX) {
                val index = ((699 - y) * 1100 + x) * 4
                if (idle.get(index) != hovered.get(index)) changed++
            }
            assertTrue(changed > 10, "Hover must draw an underline below the dialog option")
        } finally {
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
