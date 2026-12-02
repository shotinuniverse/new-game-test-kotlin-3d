package game.client

import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.sin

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
    private val model = MinecraftModel()
    private var jumpQueued = false

    fun eyeHeight() = position.y + ModelRenderer.totalHeight() - 0.2f
    fun isOnGround() = onGround

    /**
     * Запоминает нажатие прыжка до следующего [update]. Нужно, когда нажатие и
     * отпускание пришли между кадрами (низкий FPS): удержание в [PlayerInput]
     * уже false, а прыжок всё равно должен сработать.
     */
    fun queueJump() {
        jumpQueued = true
    }

    fun update(dt: Float, input: PlayerInput, interactables: List<InteractableObject>) {
        _lastInput = input
        val interactableBoxes = interactables.map { it.collisionBox }
        val modelBB = ModelRenderer.getBoundingBox()
        val allSolids: List<CollisionBox> = Chunk.solidChunks.toList() + interactableBoxes

        val forward = if (input.forward) 1f else 0f - if (input.backward) 1f else 0f
        val sideways = if (input.right) 1f else 0f - if (input.left) 1f else 0f

        val sinYaw = kotlin.math.sin(yaw)
        val cosYaw = kotlin.math.cos(yaw)

        // Бег: умножаем скорость если зажата Shift
        val speed = if (input.sprint) MOVE_SPEED * SPRINT_MULTIPLIER else MOVE_SPEED

        // Присед: зажата C
        val crouchSpeedMultiplier = if (this.isCrouching) 0.4f else 1f

        // Движение по земле чисто горизонтальное. Раньше forward умножался
        // на cos(pitch): pitch копился от вертикальной мыши и на предельных
        // углах cos -> 0, и персонаж «застывал» на месте без видимой причины.
        val moveX = (sinYaw * forward - cosYaw * sideways) * speed * crouchSpeedMultiplier * dt
        val moveZ = (-cosYaw * forward - sinYaw * sideways) * speed * crouchSpeedMultiplier * dt

        // --- X-скольжение: проверяем 3D AABB со ВСЕМИ solids (ground + interactable) ---
        val testX = position.x + moveX
        var canMoveX = true
        for (solid in allSolids) {
            if (bbCollides3D(testX, position.y, position.z, modelBB, solid)) {
                canMoveX = false
                break
            }
        }
        if (canMoveX) position.x = testX

        // --- Z-скольжение: проверяем 3D AABB со ВСЕМИ solids (ground + interactable) ---
        val testZ = position.z + moveZ
        var canMoveZ = true
        for (solid in allSolids) {
            if (bbCollides3D(position.x, position.y, testZ, modelBB, solid)) {
                canMoveZ = false
                break
            }
        }
        if (canMoveZ) position.z = testZ

        // --- Y-коллизия (гравитация + прыжок + запрыгивание) ---
        val modelBBMinY = modelBB.minY
        val modelBBMaxY = modelBB.maxY
        val prevPosY = position.y
        val prevMinY = position.y + modelBBMinY
        val prevMaxY = position.y + modelBBMaxY

        velocity.y += GRAVITY * dt

        // Прыжок по удержанию (input.jump) или по запомненному короткому нажатию
        val wantsJump = input.jump || jumpQueued
        jumpQueued = false
        if (wantsJump && onGround) {
            velocity.y = JUMP_FORCE
            onGround = false
        }

        // Применяем вертикальное движение
        position.y += velocity.y * dt

        val newMinY = position.y + modelBBMinY
        val newMaxY = position.y + modelBBMaxY
        onGround = false

        if (velocity.y <= 0f) {
            // === ПАДЕНИЕ ВНИЗ: проверяем ВСЕ solids (ground + interactable) ===
            for (solid in allSolids) {
                val topY = solid.maxY
                // Проверяем XZ overlap — стоим ли мы над этим блоком
                if (bbXZOverlaps(position.x, position.z, solid, modelBB)) {
                    // Если наш низ прошёл сквозь верх блока — ставим на него
                    if (newMinY <= topY && prevMinY > topY - 0.01f) {
                        position.y = topY - modelBBMinY
                        velocity.y = 0f
                        onGround = true
                        break
                    }
                    // Также проверяем: если мы всё ещё над блоком и ниже его верха
                    if (newMinY <= topY) {
                        position.y = topY - modelBBMinY
                        velocity.y = 0f
                        onGround = true
                        break
                    }
                }
            }
        } else {
            // === ДВИЖЕНИЕ ВВЕРХ: запрыгивание на кубы ===
            // Проверяем все solids — если упираемся головой, скользим вдоль стены
            var hitCeiling = false
            var ceilingY: Float? = null

            for (solid in allSolids) {
                if (bbCollides3D(position.x, position.y, position.z, modelBB, solid)) {
                    // Полное 3D пересечение — уперлись в потолок/крышу блока
                    // Определяем, сверху ли это
                    val solidCenterY = solid.centerY()
                    val playerCenterY = position.y + modelBB.centerY()
                    if (solidCenterY > playerCenterY) {
                        // Это блок сверху — запрыгивание
                        hitCeiling = true
                        if (ceilingY == null || solid.maxY > ceilingY!!) {
                            ceilingY = solid.maxY
                        }
                    }
                }
            }

            if (hitCeiling && ceilingY != null) {
                // Попытка запрыгнуть: если голова уперлась, проверяем можно ли подняться
                val climbHeight = ceilingY!!
                // Позиция ног на вершине блока
                val requiredY = climbHeight - modelBBMinY

                // Если блок не слишком высокий для запрыгивания (<= 2 единицы от текущей позиции)
                if (climbHeight - prevMinY <= 2.0f) {
                    // Проверяем, не пересекается ли новая позиция с другими блоками
                    var canClimb = true
                    for (solid in allSolids) {
                        // Пропускаем блок, на который запрыгиваем
                        if (solid.maxY == ceilingY) continue
                        if (bbCollides3D(position.x, requiredY, position.z, modelBB, solid)) {
                            canClimb = false
                            break
                        }
                    }
                    if (canClimb) {
                        // Запрыгиваем!
                        position.y = requiredY
                        velocity.y = 0f
                        onGround = true
                    } else {
                        // Не удалось запрыгнуть — откат
                        position.y = prevPosY
                        velocity.y = 0f
                    }
                } else {
                    // Блок слишком высокий — останавливаемся
                    position.y = prevPosY
                    velocity.y = 0f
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
        if (hasMovement && !this.isCrouching) {
            animTime += dt * if (input.sprint) 14f else 8f
        } else if (this.isCrouching && hasMovement) {
            animTime += dt * 5f
        } else if (!this.isCrouching && !hasMovement) {
            // Idle анимация всегда идёт
            animTime += dt * 1f
        }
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

    /**
     * Полная 3D коллизия — проверяет пересечение по X, Y и Z.
     * Используется для X/Z скольжения чтобы не проходить сквозь стены.
     */
    private fun bbCollides3D(px: Float, py: Float, pz: Float, modelBB: CollisionBox, solid: CollisionBox): Boolean {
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

        // Модель: лицо на грани z+. Направление взгляда — (sin(yaw), -cos(yaw)),
        // поэтому к повороту под yaw добавляем 180°, иначе персонаж
        // стоит лицом к камере, а спиной к направлению движения/триггеру.
        val yawDeg = -yaw * 180f / kotlin.math.PI.toFloat() + 180f
        glRotatef(yawDeg, 0f, 1f, 0f)

        // Тень под ногами — визуально «ставит» персонажа на землю
        if (onGround) drawShadow()

        // Анимация Minecraft модели
        updateMinecraftAnimation()
        model.draw()

        glPopMatrix()
    }

    /** Мягкое тёмное пятно чуть выше поверхности под ногами персонажа. */
    private fun drawShadow() {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glColor4f(0f, 0f, 0f, 0.3f)
        val s = 0.35f
        glBegin(GL_QUADS)
        glVertex3f(-s, 0.02f, -s)
        glVertex3f(s, 0.02f, -s)
        glVertex3f(s, 0.02f, s)
        glVertex3f(-s, 0.02f, s)
        glEnd()
        glDisable(GL_BLEND)
    }

    private fun updateMinecraftAnimation() {
        val hasMovement = _lastInput.forward || _lastInput.backward || (_lastInput.left xor _lastInput.right)
        val isSprinting = _lastInput.sprint && hasMovement
        val isJumping = !onGround && velocity.y > 0f
        val isFalling = !onGround && velocity.y < 0f

        model.reset()

        when {
            isJumping -> {
                model.leftArmRotX = -1.5f
                model.rightArmRotX = -1.5f
                model.leftLegRotX = -0.5f
                model.rightLegRotX = -0.5f
            }
            isFalling -> {
                model.leftArmRotX = -0.5f + sin(System.currentTimeMillis().toFloat() * 0.01f) * 0.3f
                model.rightArmRotX = -0.5f - sin(System.currentTimeMillis().toFloat() * 0.01f) * 0.3f
            }
            this.isCrouching && hasMovement -> {
                model.leftArmRotX = -0.4f - sin(animTime * 5f) * 0.2f
                model.rightArmRotX = -0.4f + sin(animTime * 5f) * 0.2f
                model.leftLegRotX = -0.4f + sin(animTime * 5f) * 0.15f
                model.rightLegRotX = -0.4f - sin(animTime * 5f) * 0.15f
            }
            this.isCrouching -> {
                model.leftArmRotX = -0.4f
                model.rightArmRotX = -0.4f
                model.leftLegRotX = -0.5f
                model.rightLegRotX = -0.5f
            }
            isSprinting -> {
                model.leftArmRotX = -sin(animTime * 14f) * 1.2f - 0.5f
                model.rightArmRotX = sin(animTime * 14f) * 1.2f - 0.5f
                model.leftLegRotX = sin(animTime * 14f) * 0.8f
                model.rightLegRotX = -sin(animTime * 14f) * 0.8f
            }
            hasMovement -> {
                model.leftArmRotX = -sin(animTime * 8f) * 0.5f
                model.rightArmRotX = sin(animTime * 8f) * 0.5f
                model.leftLegRotX = sin(animTime * 8f) * 0.5f
                model.rightLegRotX = -sin(animTime * 8f) * 0.5f
            }
            else -> {
                model.leftArmRotX = sin(animTime * 1.5f) * 0.02f
                model.rightArmRotX = -sin(animTime * 1.5f) * 0.02f
            }
        }
    }
}
