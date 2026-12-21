package game.client

import org.lwjgl.glfw.GLFW.*
import java.nio.file.Files
import kotlin.test.*

class ControlsTest {
    @Test fun rebindPersistAndReset() {
        val path = Files.createTempDirectory("controls").resolve("keys")
        val keys = Controls(path)
        assertEquals(GLFW_KEY_1, keys.action(GLFW_KEY_KP_1))
        assertEquals(GLFW_KEY_LEFT_SHIFT, keys.action(GLFW_KEY_RIGHT_SHIFT))
        assertNotNull(keys.assign(GLFW_KEY_M, GLFW_KEY_W))
        assertNotNull(keys.assign(GLFW_KEY_M, GLFW_KEY_ESCAPE))
        assertNull(keys.assign(GLFW_KEY_M, GLFW_KEY_B))
        assertNull(keys.assign(GLFW_KEY_1, GLFW_KEY_M))
        assertNull(keys.action(GLFW_KEY_KP_1))
        assertNull(keys.assign(ATTACK, GLFW_KEY_F))
        assertNull(keys.assign(BLOCK, ATTACK))
        val restored = Controls(path)
        assertEquals(GLFW_KEY_1, restored.action(GLFW_KEY_M))
        assertEquals(GLFW_KEY_M, restored.action(GLFW_KEY_B))
        assertEquals(ATTACK, restored.action(GLFW_KEY_F))
        assertEquals(BLOCK, restored.action(ATTACK))
        assertNull(restored.reset())
        assertEquals(GLFW_KEY_M, Controls(path).action(GLFW_KEY_M))
    }

    @Test fun menuCancelsCaptureBeforeClosing() {
        val keys = Controls(Files.createTempDirectory("controls").resolve("keys"))
        val menu = ControlsMenu(keys)
        menu.show()
        menu.layout(900f,680f,70f,115f,true)
        assertTrue(menu.capture(GLFW_KEY_S))
        menu.back()
        assertTrue(menu.open)
        assertFalse(menu.capture(GLFW_KEY_Q))
        menu.layout(900f,680f,70f,115f,true)
        assertTrue(menu.capture(GLFW_KEY_Q))
        assertEquals(GLFW_KEY_W,keys.action(GLFW_KEY_Q))
        menu.back()
        assertFalse(menu.open)
    }
}
