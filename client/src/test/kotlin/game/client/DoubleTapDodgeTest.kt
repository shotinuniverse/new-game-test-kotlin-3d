package game.client

import org.lwjgl.glfw.GLFW.GLFW_KEY_A
import org.lwjgl.glfw.GLFW.GLFW_KEY_D
import org.lwjgl.glfw.GLFW.GLFW_KEY_Q
import org.lwjgl.glfw.GLFW.GLFW_KEY_S
import org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE
import org.lwjgl.glfw.GLFW.GLFW_KEY_W
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DoubleTapDodgeTest {
    @Test fun secondPressOfSameDirectionWithinWindowTriggersOneDodge() {
        val doubleTap = DoubleTapDodge()
        assertFalse(doubleTap.press(GLFW_KEY_W, 10.0))
        assertTrue(doubleTap.press(GLFW_KEY_W, 10.18))
        // После срабатывания серия закрыта: третий быстрый тычок не даёт второй уклон.
        assertFalse(doubleTap.press(GLFW_KEY_W, 10.25))
        assertTrue(doubleTap.press(GLFW_KEY_W, 10.40))
    }

    @Test fun slowSecondPressOnlyStartsANewWindow() {
        val doubleTap = DoubleTapDodge()
        assertFalse(doubleTap.press(GLFW_KEY_S, 1.0))
        assertFalse(doubleTap.press(GLFW_KEY_S, 1.0 + DoubleTapDodge.WINDOW_SECONDS + 0.001))
        assertTrue(doubleTap.press(GLFW_KEY_S, 1.0 + DoubleTapDodge.WINDOW_SECONDS + 0.15))
    }

    @Test fun windowBoundaryIsInclusive() {
        val doubleTap = DoubleTapDodge()
        assertFalse(doubleTap.press(GLFW_KEY_A, 2.0))
        assertTrue(doubleTap.press(GLFW_KEY_A, 2.0 + DoubleTapDodge.WINDOW_SECONDS))
    }

    @Test fun everyMovementBindingCanBeDoubleTapped() {
        for (direction in listOf(GLFW_KEY_W, GLFW_KEY_A, GLFW_KEY_S, GLFW_KEY_D)) {
            val doubleTap = DoubleTapDodge()
            assertFalse(doubleTap.press(direction, 0.0), "first press $direction")
            assertTrue(doubleTap.press(direction, 0.15), "second press $direction")
        }
    }

    @Test fun differentDirectionsDoNotPairInOneDodge() {
        val doubleTap = DoubleTapDodge()
        assertFalse(doubleTap.press(GLFW_KEY_W, 0.0))
        assertFalse(doubleTap.press(GLFW_KEY_D, 0.1))
        assertFalse(doubleTap.press(GLFW_KEY_W, 0.2))
        // Последние две попытки — снова W, поэтому следующая W через 0.05 с завершает пару.
        assertTrue(doubleTap.press(GLFW_KEY_W, 0.25))
    }

    @Test fun nonMovementKeysNeverTriggerAndResetClearsPendingTap() {
        val doubleTap = DoubleTapDodge()
        assertFalse(doubleTap.press(GLFW_KEY_Q, 0.0))
        assertFalse(doubleTap.press(GLFW_KEY_Q, 0.1))
        assertFalse(doubleTap.press(GLFW_KEY_SPACE, 0.2))
        assertFalse(doubleTap.press(GLFW_KEY_W, 0.3))
        doubleTap.reset()
        assertFalse(doubleTap.press(GLFW_KEY_W, 0.4))
    }
}
