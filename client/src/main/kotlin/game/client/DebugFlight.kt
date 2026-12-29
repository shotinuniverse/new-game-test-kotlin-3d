package game.client

import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2
import kotlin.math.hypot

/** Local inspection camera. Its position never enters player or network state. */
internal class DebugFlight {
    var active = false
        private set
    val position = Vector3f()
    private var yaw = 0f

    fun lookFrom(x: Float, y: Float, z: Float, tx: Float, ty: Float, tz: Float) {
        active = true
        position.set(x,y,z)
        yaw = atan2(tx-x, -(tz-z))
        pitch = atan2(ty-y, hypot(tx-x,tz-z))
    }
    private var pitch = 0f

    fun toggle(feet: Vector3f, heading: Float) {
        active = !active
        if (active) {
            position.set(feet.x, feet.y + 3f, feet.z)
            yaw = heading
            pitch = 0f
        }
    }

    fun survey() {
        active = true
        position.set(0f, 65f, 80f)
        yaw = 0f
        pitch = -.6f
    }

    fun landscapeSurvey() {
        active = true
        position.set(0f, 55f, 15f)
        yaw = 0f
        pitch = -.45f
    }

    fun rotate(dx: Float, dy: Float, sensitivity: Float) {
        yaw += dx * 0.003f * sensitivity
        pitch = (pitch - dy * 0.003f * sensitivity).coerceIn(-1.54f, 1.54f)
    }

    fun target() = Vector3f(position).add(sin(yaw)*cos(pitch), sin(pitch), -cos(yaw)*cos(pitch))

    fun move(window: Long, dt: Float) {
        fun held(key: Int) = if (glfwGetKey(window, key) == GLFW_PRESS) 1f else 0f
        val forward = held(GLFW_KEY_W) - held(GLFW_KEY_S)
        val side = held(GLFW_KEY_D) - held(GLFW_KEY_A)
        val vertical = held(GLFW_KEY_SPACE) - held(GLFW_KEY_Q)
        val direction = Vector3f(
            sin(yaw)*forward + cos(yaw)*side, vertical,
            -cos(yaw)*forward + sin(yaw)*side
        )
        if (direction.lengthSquared() == 0f) return
        val sprint = held(GLFW_KEY_LEFT_SHIFT) + held(GLFW_KEY_RIGHT_SHIFT) > 0f
        val speed = if (sprint) 60f else 16f
        position.fma(dt * speed, direction.normalize())
    }
}
