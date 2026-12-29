package game.client

import game.shared.InventoryEntry
import game.shared.PlayerEquipment
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.Weapon
import game.shared.WorldSnapshot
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
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BeltPanelIconRenderTest {
    private val shop = listOf(
        ShopEntry(101, "sword", "Меч", 150),
        ShopEntry(102, "knife", "Нож", 2),
        ShopEntry(103, "axe", "Топор", 5),
        ShopEntry(104, "dagger", "Кинжал", 10),
        ShopEntry(105, "pistol", "Пистолет", 250),
    )

    private fun snap(meleeId: Long?, row: InventoryEntry?, active: Weapon = Weapon.SWORD) = WorldSnapshot(
        selfId = 1,
        players = listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f, weapon = active)),
        shop = shop,
        inventory = emptyList(),
        equipment = PlayerEquipment(meleeId = meleeId),
        equippedInventory = listOfNotNull(row),
    )

    @Test fun hudAndInventoryPanelDrawIconsFromEquippedInstance() {
        assumeTrue(!GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(1200, 800, "belt icons", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            Ui.init()
            val images = mutableMapOf<String, BufferedImage>()
            val drawn = mutableListOf<String>()
            fun image(key: String): BufferedImage? {
                drawn += key
                images[key]?.let { return it }
                val file = File("../server/src/main/resources/static-images/$key.png")
                    .takeIf { it.isFile } ?: File("src/main/resources/interface/$key.png")
                val loaded = if (file.isFile) ImageIO.read(file) else null
                if (loaded != null) images[key] = loaded
                return loaded
            }
            val art = InventoryArt(::image)
            val player = Player()
            val fbWBuf = BufferUtils.createIntBuffer(1)
            val fbHBuf = BufferUtils.createIntBuffer(1)
            glfwGetFramebufferSize(window, fbWBuf, fbHBuf)
            val fbW = fbWBuf.get(0)
            val fbH = fbHBuf.get(0)

            fun hotbarIconsInPanel(snap: WorldSnapshot?, useHud: Boolean): List<String> {
                drawn.clear()
                glViewport(0, 0, fbW, fbH)
                glMatrixMode(GL_PROJECTION)
                glLoadIdentity()
                glOrtho(0.0, fbW.toDouble(), fbH.toDouble(), 0.0, -1.0, 1.0)
                glMatrixMode(GL_MODELVIEW)
                glLoadIdentity()
                glClearColor(0.05f, 0.04f, 0.03f, 1f)
                glClear(GL_COLOR_BUFFER_BIT)
                glEnable(GL_BLEND)
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                if (useHud) {
                    HudBelt.draw(fbW.toFloat(), fbH.toFloat(), player, QuickBelt(), art, { ((it + 1) % 10).toString() },
                        100, 100, ::image, snapshot = snap)
                } else {
                    InventoryPanel().draw(fbW.toFloat(), fbH.toFloat(), -1f, -1f, player, snap,
                        wear = {}, close = {}, image = ::image) { _, _, _, _, _, _ -> }
                }
                assertEquals(GL_NO_ERROR, glGetError())
                return drawn.filter { it.startsWith("hotbar-") }
            }

            fun hudSlotHash(): Int {
                glFinish()
                val scale = HudBelt.scaleFor(fbW.toFloat())
                val left = (828f * scale + 8f).toInt()
                val top = ((fbH - (156f + 18f) * scale) + 56f * scale + 8f).toInt()
                val w = (44f * scale).toInt()
                val h = (44f * scale).toInt()
                val pixels = BufferUtils.createByteBuffer(w * h * 4)
                glReadPixels(left, fbH - (top + h), w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                var hash = 1
                repeat(w * h * 4) { hash = 31 * hash + pixels.get().toInt() }
                return hash
            }

            val slotHashes = mutableMapOf<String, Int>()
            val cases = listOf(
                Triple("saber", snap(1, InventoryEntry(1, 101, 100)), "hotbar-saber"),
                Triple("knife-holstered", snap(2, InventoryEntry(2, 102, 40), Weapon.HOLSTERED), "hotbar-knife"),
                Triple("axe-broken", snap(3, InventoryEntry(3, 103, 0)), "hotbar-axe-broken"),
                Triple("dagger", snap(4, InventoryEntry(4, 104, 88)), "hotbar-dagger"),
                Triple("empty", snap(null, null), null),
            )
            for ((tag, s, expected) in cases) {
                val hud = hotbarIconsInPanel(s, useHud = true)
                slotHashes[tag] = hudSlotHash()
                renderToPng("build/belt-$tag-hud.png")
                val panel = hotbarIconsInPanel(s, useHud = false)
                renderToPng("build/belt-$tag-panel.png")
                val hudMelee = hud.filter { !it.startsWith("hotbar-pistol") }
                val panelMelee = panel.filter { !it.startsWith("hotbar-pistol") }
                if (expected == null) {
                    assertTrue(hudMelee.isEmpty() && panelMelee.isEmpty(), "Empty slot must not draw a weapon icon")
                } else {
                    assertEquals(listOf(expected), hudMelee, "HUD $tag")
                    assertEquals(listOf(expected), panelMelee, "Panel $tag")
                }
            }

            assertNotEquals(slotHashes["saber"], slotHashes["knife-holstered"])
            assertNotEquals(slotHashes["saber"], slotHashes["empty"])
            assertNotEquals(slotHashes["knife-holstered"], slotHashes["empty"])

            // Смена экземпляра того же типа внутри одного кадра без перезапуска: рамка и иконка одного invId.
            val knifeA = snap(10, InventoryEntry(10, 102, 0))
            val knifeB = snap(11, InventoryEntry(11, 102, 70))
            assertEquals(listOf("hotbar-knife-broken"), hotbarIconsInPanel(knifeA, true))
            assertEquals(listOf("hotbar-knife"), hotbarIconsInPanel(knifeB, true))
            assertEquals(listOf("hotbar-knife-broken"), hotbarIconsInPanel(knifeA, false))
            assertEquals(listOf("hotbar-knife"), hotbarIconsInPanel(knifeB, false))

            // Пустой слот пистолета тоже не рисует фантомный пистолет, а целый — рисует.
            val pistolSnap = snap(null, null).copy(
                equipment = PlayerEquipment(meleeId = 2, pistolId = 50),
                equippedInventory = listOf(InventoryEntry(2, 102, 40), InventoryEntry(50, 105, 10)),
            )
            assertEquals(listOf("hotbar-knife", "hotbar-pistol"), hotbarIconsInPanel(pistolSnap, true))
            assertEquals(listOf("hotbar-knife"), hotbarIconsInPanel(knifeB, true))
        } finally {
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    private fun renderToPng(path: String) {
        glFinish()
        val vp = BufferUtils.createIntBuffer(4)
        glGetIntegerv(GL_VIEWPORT, vp)
        val w = vp.get(2)
        val h = vp.get(3)
        val pixels = BufferUtils.createByteBuffer(w * h * 4)
        glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) {
            val r = pixels.get().toInt() and 255
            val g = pixels.get().toInt() and 255
            val b = pixels.get().toInt() and 255
            pixels.get()
            image.setRGB(x, h - y - 1, (r shl 16) or (g shl 8) or b)
        }
        ImageIO.write(image, "png", File(path))
        assertNotEquals(0, image.getRGB(600, 400))
    }
}
