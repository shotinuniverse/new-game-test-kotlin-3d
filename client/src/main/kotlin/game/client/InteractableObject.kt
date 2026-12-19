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
    }

    open fun draw(playerPos: Vector3f) {
        val x = position.x
        val y = position.y
        val z = position.z
        glPushMatrix()
        glTranslatef(x,y+height/2f,z)
        glScalef(width,height,depth)
        AcademyCargo.draw(interacted)
        glPopMatrix()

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
                    y + height * 0.89f,
                    z + dirZ * indicatorDist
                )
            }
        }
    }

    private fun drawInteractionIndicator(x: Float, y: Float, z: Float) {
        val time = glfwGetTime().toFloat()
        val pulse = (kotlin.math.sin(time * 4f) * 0.5f + 0.5f) * 0.3f + 0.7f
        glBegin(GL_LINES)
        glColor4f(1f, 0.81f, 0.39f, pulse)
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
