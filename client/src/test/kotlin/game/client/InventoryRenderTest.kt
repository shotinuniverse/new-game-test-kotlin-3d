package game.client

import game.shared.Outfit
import game.shared.WearSlot
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL30.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.*

class InventoryRenderTest {
    @Test fun outfits() {
        org.junit.jupiter.api.Assumptions.assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 0)
        val w = 1140
        val h = 752
        val win = glfwCreateWindow(w,h,"preview",0,0)
        check(win != 0L)
        glfwMakeContextCurrent(win)
        GL.createCapabilities()
        // A hidden window's default framebuffer can be affected by the desktop compositor.
        // Render into an owned, non-multisampled framebuffer for repeatable pixel comparisons.
        val framebuffer = glGenFramebuffers()
        val color = glGenTextures()
        val depth = glGenRenderbuffers()
        glBindTexture(GL_TEXTURE_2D, color)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L)
        glBindRenderbuffer(GL_RENDERBUFFER, depth)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth)
        assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER))
        glViewport(0, 0, w, h)
        glReadBuffer(GL_COLOR_ATTACHMENT0)
        Ui.init()
        glMatrixMode(GL_PROJECTION)
        glOrtho(0.0,w.toDouble(),h.toDouble(),0.0,-1.0,1.0)
        glMatrixMode(GL_MODELVIEW)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA)
        val panel = InventoryPanel()
        val player = Player()
        val buttons = mutableListOf<()->Unit>()
        val data = ByteBuffer.allocateDirect(w*h*4)
        var bagSnapshot: game.shared.WorldSnapshot? = null
        fun render(name: String): Int {
            buttons.clear()
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            panel.draw(w.toFloat(),h.toFloat(),0f,0f,player,bagSnapshot,{ player.wardrobe=it },{}) { _,_,_,_,_,action ->
                buttons.add(action)
            }
            data.clear()
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,data)
            assertEquals(0,glGetError())
            val img = BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
            data.rewind()
            for(y in 0 until h) for(x in 0 until w) img.setRGB(x,h-y-1,data.int ushr 8)
            if (name.isNotEmpty()) ImageIO.write(img,"png",File("build/$name.png"))
            return img.getRGB(390,150,360,390,null,0,360).contentHashCode()
        }
        try {
            render("daily")
            buttons[2]()
            assertEquals(Outfit.STEALTH,player.wardrobe.outfit)
            val shadow = render("shadow")
            for (slot in WearSlot.entries) {
                buttons[4+slot.ordinal]()
                assertFalse(player.wardrobe.wearing(slot))
                assertNotEquals(shadow,render(""),slot.name)
                buttons[4+slot.ordinal]()
                assertTrue(player.wardrobe.wearing(slot))
                assertEquals(shadow,render(""))
            }
            buttons[1]()
            assertEquals(Outfit.DAILY,player.wardrobe.outfit)
            assertNotEquals(shadow,render("daily-back"))
            bagSnapshot = game.shared.WorldSnapshot(1, listOf(game.shared.PlayerSnapshot(1, 0f, 0f, 0f, 0f)),
                shop = listOf(game.shared.ShopEntry(1,"sword","Меч",150),
                    game.shared.ShopEntry(2,"pistol_ammo","Пуля для пистолета",5),
                    game.shared.ShopEntry(3,"book_locks","Трактат о замках",60)),
                inventory = listOf(game.shared.InventoryEntry(1,1),game.shared.InventoryEntry(2,2),
                    game.shared.InventoryEntry(3,2),game.shared.InventoryEntry(4,3)))
            render("inventory-bag")
        } finally {
            Ui.dispose()
            ObjModels.dispose()
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glDeleteRenderbuffers(depth)
            glDeleteTextures(color)
            glDeleteFramebuffers(framebuffer)
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
