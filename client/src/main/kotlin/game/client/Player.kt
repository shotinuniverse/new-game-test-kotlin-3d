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
        const val SPRINT_MULTIPLIER = 1.8f
        const val INTERACTION_RANGE = 3f
        const val CYLINDER_SLICES = 16
    }

    var position = Vector3f(0f, 0f, 0f)
    var velocity = Vector3f(0f, 0f, 0f)
    var yaw = 0f
    var pitch = 0f
    var onGround: Boolean = false
    var isCrouching = false
    private var animTime = 0f
    private var _lastInput = PlayerInput()

    fun eyeHeight() = position.y + ModelRenderer.totalHeight() - 0.2f
    fun isOnGround() = onGround

    fun update(dt: Float, input: PlayerInput, interactables: List<InteractableObject>) {
        _lastInput = input
        val interactableBoxes = interactables.map { it.collisionBox }
        val modelBB = ModelRenderer.getBoundingBox()
        val allSolids: List<CollisionBox> = Chunk.solidChunks.toList() + interactableBoxes

        val forward = if (input.forward) 1f else 0f - if (input.backward) 1f else 0f
        val sideways = if (input.right) 1f else 0f - if (input.left) 1f else 0f

        val sinYaw = kotlin.math.sin(yaw)
        val cosYaw = kotlin.math.cos(yaw)
        val cosPitch = kotlin.math.cos(pitch)

        // Бег: умножаем скорость если зажата Shift
        val speed = if (input.sprint) MOVE_SPEED * SPRINT_MULTIPLIER else MOVE_SPEED

        // Присед: зажата C
        isCrouching = isCrouching // управляется извне через player.isCrouching
        val crouchSpeedMultiplier = if (isCrouching) 0.4f else 1f

        val moveX = (sinYaw * forward * cosPitch - cosYaw * sideways) * speed * crouchSpeedMultiplier * dt
        val moveZ = (-cosYaw * forward * cosPitch - sinYaw * sideways) * speed * crouchSpeedMultiplier * dt

        // X-скольжение: bounding box vs interactable объекты (ground игнорируем)
        val testX = position.x + moveX
        var canMoveX = true
        for (solid in interactableBoxes) {
            if (bbCollides(testX, position.y, position.z, modelBB, solid)) {
                canMoveX = false
                break
            }
        }
        if (canMoveX) position.x = testX

        // Z-скольжение
        val testZ = position.z + moveZ
        var canMoveZ = true
        for (solid in interactableBoxes) {
            if (bbCollides(position.x, position.y, testZ, modelBB, solid)) {
                canMoveZ = false
                break
            }
        }
        if (canMoveZ) position.z = testZ

        // Y-коллизия (гравитация + прыжок)
        val modelBBMinY = modelBB.minY
        val modelBBMaxY = modelBB.maxY
        val prevMinY = position.y + modelBBMinY
        val prevMaxY = position.y + modelBBMaxY

        velocity.y += GRAVITY * dt

        if (input.jump && onGround) {
            velocity.y = JUMP_FORCE
            onGround = false
        }

        // Всегда двигаем по Y
        position.y += velocity.y * dt

        val newMinY = position.y + modelBBMinY
        val newMaxY = position.y + modelBBMaxY
        onGround = false

        if (velocity.y <= 0f) {
            // Падение: проверяем, что нижняя часть тела пересекает поверхность сверху
            for (solid in allSolids) {
                val topY = solid.maxY
                if (bbXZOverlaps(position.x, position.z, solid, modelBB)) {
                    if (newMinY <= topY && prevMinY >= topY - 0.05f) {
                        position.y = topY - modelBBMinY
                        velocity.y = 0f
                        onGround = true
                        break
                    }
                }
            }
        } else {
            // Прыжок вверх: проверяем удар головой
            for (solid in allSolids) {
                val topY = solid.maxY
                if (bbXZOverlaps(position.x, position.z, solid, modelBB)) {
                    if (newMaxY >= topY && prevMaxY <= topY + 0.05f) {
                        position.y = topY - modelBBMaxY
                        velocity.y = 0f
                        break
                    }
                }
            }
        }

        // Фоллбэк: если упал слишком низко — респавн
        if (position.y < -50f) {
            position.y = 10f
            position.x = 0f
            position.z = 0f
            velocity.y = 0f
            onGround = false
        }

        // Обновляем анимационный таймер
        val hasMovement = input.forward || input.backward || (input.left xor input.right)
        if (hasMovement && !isCrouching) {
            animTime += dt * if (input.sprint) 14f else 8f
        }
    }

    fun getAnimationParams(): Animator.AnimationParams {
        val state = when {
            !onGround && velocity.y > 0f -> Animator.State.JUMP
            isCrouching && (_lastInput.forward || _lastInput.backward || (_lastInput.left xor _lastInput.right)) -> Animator.State.CROUCH_WALK
            isCrouching -> Animator.State.CROUCH
            else -> Animator.State.IDLE
        }
        return Animator.AnimationParams(
            state = state,
            time = animTime,
            speed = 1f,
            isCrouching = isCrouching,
            isJumping = state == Animator.State.JUMP
        )
    }

    /**
     * Проверяет пересечение bounding box персонажа (со смещением px,py,pz) с solid box.
     * Используется для X/Z скольжения — ground игнорируется.
     */
    private fun bbCollides(px: Float, py: Float, pz: Float, modelBB: CollisionBox, solid: CollisionBox): Boolean {
        val minX = modelBB.minX + px
        val maxX = modelBB.maxX + px
        val minY = modelBB.minY + py
        val maxY = modelBB.maxY + py
        val minZ = modelBB.minZ + pz
        val maxZ = modelBB.maxZ + pz
        return minX < solid.maxX && maxX > solid.minX &&
            minY < solid.maxY && maxY > solid.minY &&
            minZ < solid.maxZ && maxZ > solid.minZ
    }

    /**
     * Проверяет, что bounding box персонажа пересекает solid по XZ (без Y).
     * Используется для определения, стоит ли персонаж на поверхности.
     */
    private fun bbXZOverlaps(px: Float, pz: Float, solid: CollisionBox, modelBB: CollisionBox): Boolean {
        val minX = modelBB.minX + px
        val maxX = modelBB.maxX + px
        val minZ = modelBB.minZ + pz
        val maxZ = modelBB.maxZ + pz
        return minX < solid.maxX && maxX > solid.minX &&
            minZ < solid.maxZ && maxZ > solid.minZ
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

        glPushMatrix()
        glTranslatef(x, y, z)

        val yawDeg = -yaw * 180f / kotlin.math.PI.toFloat()
        glRotatef(yawDeg, 0f, 1f, 0f)

        Animator.drawAnimated(getAnimationParams())

        glPopMatrix()
    }
}
