package game.client

import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*

class Player {

    companion object {
        const val PLAYER_WIDTH = 0.4f
        const val PLAYER_HEIGHT = 1.0f
        const val GRAVITY = -20f
        const val JUMP_FORCE = 8.0f
        const val MOVE_SPEED = 6f
        const val INTERACTION_RANGE = 3f
        const val CYLINDER_SLICES = 16
    }

    var position = Vector3f(0f, 0f, 0f)
    var velocity = Vector3f(0f, 0f, 0f)
    var yaw = 0f
    var pitch = 0f
    var onGround: Boolean = false

    fun eyeHeight() = position.y + PLAYER_HEIGHT - 0.2f
    fun isOnGround() = onGround

    fun update(dt: Float, input: PlayerInput, interactables: List<InteractableObject>) {
        val interactableBoxes = interactables.map { it.collisionBox }
        val allSolids: List<CollisionBox> = Chunk.solidChunks.toList() + interactableBoxes

        val forward = if (input.forward) 1f else 0f - if (input.backward) 1f else 0f
        val sideways = if (input.right) 1f else 0f - if (input.left) 1f else 0f

        val sinYaw = kotlin.math.sin(yaw)
        val cosYaw = kotlin.math.cos(yaw)
        val cosPitch = kotlin.math.cos(pitch)

        val moveX = (sinYaw * forward * cosPitch - cosYaw * sideways) * MOVE_SPEED * dt
        val moveZ = (-cosYaw * forward * cosPitch - sinYaw * sideways) * MOVE_SPEED * dt

        val testX = position.x + moveX
        var canMoveX = true
        for (solid in allSolids) {
            if (boxCollides(testX, position.y, position.z, solid)) {
                canMoveX = false
                break
            }
        }
        if (canMoveX) position.x = testX

        val testZ = position.z + moveZ
        var canMoveZ = true
        for (solid in allSolids) {
            if (boxCollides(position.x, position.y, testZ, solid)) {
                canMoveZ = false
                break
            }
        }
        if (canMoveZ) position.z = testZ

        val prevY = position.y
        velocity.y += GRAVITY * dt

        if (input.jump && onGround) {
            velocity.y = JUMP_FORCE
            onGround = false
        }

        val newPosY = position.y + velocity.y * dt
        onGround = false

        if (velocity.y <= 0f) {
            for (solid in allSolids) {
                val topY = solid.maxY
                if (prevY >= topY && newPosY <= topY) {
                    position.y = topY
                    velocity.y = 0f
                    onGround = true
                    break
                }
                if (newPosY < topY && newPosY + PLAYER_HEIGHT > solid.minY) {
                    position.y = topY
                    velocity.y = 0f
                    onGround = true
                    break
                }
            }
        } else {
            for (solid in allSolids) {
                val topY = solid.maxY
                if (prevY + PLAYER_HEIGHT <= topY && newPosY + PLAYER_HEIGHT >= topY) {
                    if (boxCollidesXZ(position.x, position.z, solid)) {
                        position.y = topY - PLAYER_HEIGHT
                        velocity.y = 0f
                        break
                    }
                }
            }
        }

        if (position.y < -50f) {
            position.y = 10f
            position.x = 0f
            position.z = 0f
            velocity.y = 0f
            onGround = false
        }
    }

    private fun boxCollides(px: Float, py: Float, pz: Float, box: CollisionBox): Boolean {
        val halfW = PLAYER_WIDTH
        return (px - halfW < box.maxX) && (px + halfW > box.minX) &&
            (py < box.maxY) && (py + PLAYER_HEIGHT > box.minY) &&
            (pz - halfW < box.maxZ) && (pz + halfW > box.minZ)
    }

    private fun boxCollidesXZ(px: Float, pz: Float, box: CollisionBox): Boolean {
        val halfW = PLAYER_WIDTH
        return (px - halfW < box.maxX) && (px + halfW > box.minX) &&
            (pz - halfW < box.maxZ) && (pz + halfW > box.minZ)
    }

    fun getNearbyInteractable(interactables: List<InteractableObject>): InteractableObject? {
        val forwardX = kotlin.math.sin(yaw)
        val forwardZ = -kotlin.math.cos(yaw)
        for (obj in interactables) {
            val dx = obj.position.x - position.x
            val dy = obj.position.y - position.y
            val dz = obj.position.z - position.z
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            if (dist >= INTERACTION_RANGE) continue
            val dot = forwardX * dx + forwardZ * dz
            if (dot > 0f) return obj
        }
        return null
    }

    fun draw() {
        val x = position.x
        val y = position.y
        val z = position.z
        val h = PLAYER_HEIGHT
        val r = PLAYER_WIDTH
        val slices = CYLINDER_SLICES

        glPushMatrix()
        glTranslatef(x, y, z)

        val yawDeg = -yaw * 180f / kotlin.math.PI.toFloat()
        glRotatef(yawDeg, 0f, 1f, 0f)

        glBegin(GL_TRIANGLE_STRIP)
        glColor3f(0.2f, 0.6f, 1.0f)
        for (i in 0..slices) {
            val angle = (i / slices.toFloat()) * 2f * kotlin.math.PI.toFloat()
            val cx = kotlin.math.cos(angle) * r
            val cz = kotlin.math.sin(angle) * r
            glVertex3f(cx, 0f, cz)
            glVertex3f(cx, h, cz)
        }
        glEnd()

        glBegin(GL_TRIANGLE_FAN)
        glColor3f(0.15f, 0.45f, 0.8f)
        glVertex3f(0f, 0f, 0f)
        for (i in slices downTo 0) {
            val angle = (i / slices.toFloat()) * 2f * kotlin.math.PI.toFloat()
            val cx = kotlin.math.cos(angle) * r
            val cz = kotlin.math.sin(angle) * r
            glVertex3f(cx, 0f, cz)
        }
        glEnd()

        glBegin(GL_TRIANGLE_FAN)
        glColor3f(0.25f, 0.65f, 1.1f)
        glVertex3f(0f, h, 0f)
        for (i in 0..slices) {
            val angle = (i / slices.toFloat()) * 2f * kotlin.math.PI.toFloat()
            val cx = kotlin.math.cos(angle) * r
            val cz = kotlin.math.sin(angle) * r
            glVertex3f(cx, h, cz)
        }
        glEnd()

        glPushMatrix()
        glTranslatef(0f, h * 0.6f, -(r + 0.01f))
        glColor3f(1f, 1f, 1f)
        glBegin(GL_QUADS)
        glVertex3f(-0.08f, -0.06f, 0f)
        glVertex3f(0.08f, -0.06f, 0f)
        glVertex3f(0.08f, 0.06f, 0f)
        glVertex3f(-0.08f, 0.06f, 0f)
        glEnd()

        glColor3f(0f, 0f, 0f)
        glBegin(GL_QUADS)
        glVertex3f(-0.04f, -0.02f, 0.001f)
        glVertex3f(0.0f, -0.02f, 0.001f)
        glVertex3f(0.0f, 0.02f, 0.001f)
        glVertex3f(-0.04f, 0.02f, 0.001f)
        glVertex3f(0.02f, -0.02f, 0.001f)
        glVertex3f(0.06f, -0.02f, 0.001f)
        glVertex3f(0.06f, 0.02f, 0.001f)
        glVertex3f(0.02f, 0.02f, 0.001f)
        glEnd()

        glPopMatrix()
        glPopMatrix()
    }
}
