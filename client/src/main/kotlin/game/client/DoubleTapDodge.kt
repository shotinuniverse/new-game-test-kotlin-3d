package game.client

import org.lwjgl.glfw.GLFW.GLFW_KEY_A
import org.lwjgl.glfw.GLFW.GLFW_KEY_D
import org.lwjgl.glfw.GLFW.GLFW_KEY_S
import org.lwjgl.glfw.GLFW.GLFW_KEY_W

/**
 * Двойное нажатие одной и той же клавиши движения в пределах [windowSeconds]
 * считается просьбой об уклонении. Автоповтор удержания сюда не передаётся:
 * [press] вызывается только для GLFW_PRESS.
 */
internal class DoubleTapDodge(private val windowSeconds: Double = WINDOW_SECONDS) {
    private var lastDirection: Int? = null
    private var lastPressAt = 0.0

    /** [direction] — логическое действие движения, [now] — секунды часов GLFW. */
    fun press(direction: Int, now: Double): Boolean {
        if (direction !in DIRECTIONS) return false
        val previous = lastDirection
        val elapsed = now - lastPressAt
        if (previous == direction && elapsed in 0.0..windowSeconds) {
            reset()
            return true
        }
        lastDirection = direction
        lastPressAt = now
        return false
    }

    fun reset() {
        lastDirection = null
    }

    companion object {
        const val WINDOW_SECONDS = 0.3
        val DIRECTIONS = setOf(GLFW_KEY_W, GLFW_KEY_A, GLFW_KEY_S, GLFW_KEY_D)
    }
}
