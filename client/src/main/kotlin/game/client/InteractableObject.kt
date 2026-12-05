package game.client

import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.glfwGetTime
import org.lwjgl.opengl.GL11.*
import kotlin.math.sqrt

open class InteractableObject(
    position: Vector3f,
    val width: Float = 1.5f,
    val height: Float = 1.5f,
    val depth: Float = 1.5f,
    val name: String = "Тестовый куб"
) {
    var position = Vector3f(position)
    var interacted = false
    private var r = 0.8f
    private var g = 0.4f
    private var b = 0.2f

    val collisionBox: CollisionBox by lazy {
        val halfW = width / 2f
        val halfD = depth / 2f
        CollisionBox(
            position.x - halfW, position.x + halfW,
            position.y, position.y + height,
            position.z - halfD, position.z + halfD
        )
    }

    fun interact() {
        interacted = true
        r = 0.2f; g = 0.9f; b = 0.3f
    }

    open fun draw(playerPos: Vector3f) {
        val halfW = width / 2f
        val halfD = depth / 2f
        val x = position.x
        val y = position.y
        val z = position.z

        glBegin(GL_QUADS)
        glColor3f(r * 1.3f, g * 1.3f, b * 1.3f)
        glVertex3f(x - halfW, y + height, z - halfD)
        glVertex3f(x + halfW, y + height, z - halfD)
        glVertex3f(x + halfW, y + height, z + halfD)
        glVertex3f(x - halfW, y + height, z + halfD)
        glColor3f(r * 0.5f, g * 0.5f, b * 0.5f)
        glVertex3f(x - halfW, y, z + halfD)
        glVertex3f(x + halfW, y, z + halfD)
        glVertex3f(x + halfW, y, z - halfD)
        glVertex3f(x - halfW, y, z - halfD)
        glColor3f(r, g, b)
        glVertex3f(x - halfW, y, z - halfD)
        glVertex3f(x - halfW, y + height, z - halfD)
        glVertex3f(x + halfW, y + height, z - halfD)
        glVertex3f(x + halfW, y, z - halfD)
        glColor3f(r * 0.8f, g * 0.8f, b * 0.8f)
        glVertex3f(x + halfW, y, z + halfD)
        glVertex3f(x + halfW, y + height, z + halfD)
        glVertex3f(x - halfW, y + height, z + halfD)
        glVertex3f(x - halfW, y, z + halfD)
        glColor3f(r * 0.7f, g * 0.7f, b * 0.7f)
        glVertex3f(x - halfW, y, z + halfD)
        glVertex3f(x - halfW, y + height, z + halfD)
        glVertex3f(x - halfW, y + height, z - halfD)
        glVertex3f(x - halfW, y, z - halfD)
        glColor3f(r * 0.9f, g * 0.9f, b * 0.9f)
        glVertex3f(x + halfW, y, z - halfD)
        glVertex3f(x + halfW, y + height, z - halfD)
        glVertex3f(x + halfW, y + height, z + halfD)
        glVertex3f(x + halfW, y, z + halfD)
        glEnd()

        if (!interacted) {
            val dx = playerPos.x - x
            val dz = playerPos.z - z
            val dist = sqrt(dx * dx + dz * dz)
            if (dist > 0.01f) {
                val dirX = dx / dist
                val dirZ = dz / dist
                val indicatorDist = depth / 2f + 0.2f
                drawInteractionIndicator(
                    x + dirX * indicatorDist,
                    y + height * 0.7f,
                    z + dirZ * indicatorDist
                )
            }
        }
    }

    private fun drawInteractionIndicator(x: Float, y: Float, z: Float) {
        val time = glfwGetTime().toFloat()
        val pulse = (kotlin.math.sin(time * 4f) * 0.5f + 0.5f) * 0.3f + 0.7f
        glBegin(GL_LINES)
        glColor4f(1f, 1f, 0f, pulse)
        val size = 0.15f
        glVertex3f(x, y + size, z)
        glVertex3f(x + size, y, z)
        glVertex3f(x + size, y, z)
        glVertex3f(x, y - size, z)
        glVertex3f(x, y - size, z)
        glVertex3f(x - size, y, z)
        glVertex3f(x - size, y, z)
        glVertex3f(x, y + size, z)
        glVertex3f(x, y - size * 1.5f, z)
        glVertex3f(x, y - size * 2.5f, z)
        glEnd()
    }
}
