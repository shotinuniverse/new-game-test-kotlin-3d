package game.client

import org.lwjgl.glfw.GLFW.*
import java.nio.file.Files
import kotlin.test.*

class ControlsTest {
    @Test fun qualityShortcutCyclesAllPresets() {
        val controls=Controls(Files.createTempDirectory("controls").resolve("keys"))
        assertEquals(GLFW_KEY_F6,controls.action(GLFW_KEY_F6))
        val initial=RenderQuality.current
        try {
            val presets=List(3) { RenderQuality.cycle(); RenderQuality.current }
            assertEquals(RenderQuality.entries.toSet(),presets.toSet())
            assertEquals(initial,RenderQuality.current)
        } finally { RenderQuality.current=initial }
    }

    @Test fun newActionKeepsOldAssignmentsWhenItsDefaultWasAlreadyUsed() {
        val path = Files.createTempDirectory("controls").resolve("keys")
        val saved = java.util.Properties()
        Controls(path).actions.keys.filter { it != GLFW_KEY_Q }.forEach {
            saved.setProperty(it.toString(), (if (it == GLFW_KEY_W) GLFW_KEY_Q else it).toString())
        }
        Files.newOutputStream(path).use { saved.store(it,null) }
        val restored = Controls(path)
        assertEquals(GLFW_KEY_W,restored.action(GLFW_KEY_Q))
        assertNotEquals("Q",restored.label(GLFW_KEY_Q))
    }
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
        assertFalse(menu.capture(GLFW_KEY_Z))
        menu.layout(900f,680f,70f,115f,true)
        assertTrue(menu.capture(GLFW_KEY_Z))
        assertEquals(GLFW_KEY_W,keys.action(GLFW_KEY_Z))
        menu.back()
        assertFalse(menu.open)
    }

    @Test fun stanceActionsHaveRebindableDefaults() {
        val path = Files.createTempDirectory("controls").resolve("keys")
        val keys = Controls(path)
        assertEquals(GLFW_KEY_F1, keys.action(GLFW_KEY_F1))
        assertEquals(GLFW_KEY_F2, keys.action(GLFW_KEY_F2))
        assertEquals(GLFW_KEY_F3, keys.action(GLFW_KEY_F3))
        assertTrue(keys.actions[GLFW_KEY_F1]!!.contains("натиск"))
        assertTrue(keys.actions[GLFW_KEY_F2]!!.contains("оборона"))
        assertTrue(keys.actions[GLFW_KEY_F3]!!.contains("равновесие"))
        // Стойки переназначаются и не могут занять уже занятую клавишу.
        assertNotNull(keys.assign(GLFW_KEY_F1, GLFW_KEY_F2))
        assertNull(keys.assign(GLFW_KEY_F1, GLFW_KEY_H))
        assertEquals(GLFW_KEY_F1, keys.action(GLFW_KEY_H))
        assertEquals(GLFW_KEY_F1, Controls(path).action(GLFW_KEY_H))
        // Все три действия остаются доступны в меню управления.
        val menu = ControlsMenu(keys)
        menu.show()
        menu.layout(900f, 680f, 70f, 115f, true)
        assertTrue(menu.capture(GLFW_KEY_Z))
        assertEquals(GLFW_KEY_W, keys.action(GLFW_KEY_Z))
    }
}
