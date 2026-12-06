package game.client

import game.shared.Leveling
import game.shared.PlayerSnapshot
import game.shared.WorldCollision
import game.shared.WorldRules
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.sin

class Player {

    companion object {
        const val PLAYER_WIDTH = 0.4f
        const val PLAYER_HEIGHT = 1.0f
        const val GRAVITY = -20f
        const val JUMP_FORCE = 8.0f
        const val MOVE_SPEED = WorldCollision.WALK_SPEED
        const val SPRINT_MULTIPLIER = WorldCollision.SPRINT_MULTIPLIER
        const val INTERACTION_RANGE = 3f
        const val CYLINDER_SLICES = 16
        const val ATTACK_RANGE = 2.0f
        const val ATTACK_COOLDOWN = WorldRules.ATTACK_COOLDOWN
        // То же правило, что и на сервере, — см. Leveling.RESPAWN_SECONDS
        const val RESPAWN_TIME = Leveling.RESPAWN_SECONDS
        // Монету подбираем, подойдя вплотную
        const val GOLD_PICKUP_RANGE = 1.3f

        // Здоровье и урон растут с уровнем — правила в game.shared.Leveling
        const val LEVEL_UP_EFFECT_TIME = 1.5f
        private const val LEVEL_TEXT_PIXEL = 0.05f
    }

    var position = Vector3f(0f, 0f, 0f)
    var velocity = Vector3f(0f, 0f, 0f)
    var yaw = 0f
    var pitch = 0f
    var onGround: Boolean = false
    var isCrouching = false

    // HP и прогрессия (правила уровня в Leveling)
    var hp = Leveling.maxHp(1)
    var maxHp = Leveling.maxHp(1)
    var level = 1
    var gold = 0
    var xp = 0
    var isDead = false
    var respawnTimer = 0f
    var respawnCount = 0
        private set
    // Бонусы от предметов в инвентаре: защита гасит урон, урон и здоровье прибавляются
    var defense = 0
    var damageBonus = 0
    var hpBonus = 0

    // Таймер эффекта повышения уровня
    private var levelUpEffectTime = 0f

    // Атака
    var attackCooldown = 0f
    private var isAttacking = false
    private var attackAnimTime = 0f
    private val ATTACK_ANIM_DURATION = 0.4f

    private var animTime = 0f
    private var _lastInput = PlayerInput()
    private val model = MinecraftModel()
    private val swordModel = SwordModel()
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

    /**
     * Выполняет атаку по ближайшим крипам.
     * Возвращает список нанесённого урона по каждому крипy.
     */
    fun attack(entities: List<game.client.CombatEntity>): List<Pair<game.client.CombatEntity, Int>> {
        if (!swingSword()) return emptyList()

        // Урон растёт с уровнем и от предметов (меч, кольцо)
        val damage = Leveling.attackDamage(level) + damageBonus
        val hits = mutableListOf<Pair<game.client.CombatEntity, Int>>()

        for (entity in entities) {
            if (entity.isDead) continue
            val dx = entity.position.x - position.x
            val dz = entity.position.z - position.z
            val dist = kotlin.math.sqrt(dx * dx + dz * dz)
            if (dist <= ATTACK_RANGE) {
                entity.hp -= damage
                if (entity.hp < 0) entity.hp = 0
                hits.add(entity to damage)
                if (entity.hp <= 0) {
                    entity.isDead = true
                    entity.deathTime = 0f
                    // Опыт — сразу, а золото с крипа падает монетой (её подбирают на месте)
                    gainXp(CombatEntity.XP_REWARD)
                }
            }
        }
        return hits
    }

    fun swingSword(): Boolean {
        if (isDead || attackCooldown > 0f) return false
        isAttacking = true
        attackAnimTime = 0f
        attackCooldown = ATTACK_COOLDOWN
        return true
    }

    /** Начисляет опыт; каждый новый уровень повышает здоровье и полностью лечит. */
    private fun gainXp(amount: Int) {
        xp = minOf(xp + amount, Leveling.xpForLevel(Leveling.MAX_LEVEL))
        val newLevel = Leveling.levelForXp(xp)
        if (newLevel > level) {
            level = newLevel
            maxHp = Leveling.maxHp(level) + hpBonus
            hp = maxHp
            levelUpEffectTime = LEVEL_UP_EFFECT_TIME
        }
    }

    fun adopt(saved: PlayerSnapshot) {
        applyServerState(saved)
        adoptPose(saved)
    }

    fun applyServerState(saved: PlayerSnapshot) {
        if (saved.level > level) levelUpEffectTime = LEVEL_UP_EFFECT_TIME
        if (saved.respawnCount != respawnCount || (saved.isDead && !isDead)) {
            adoptPose(saved)
            velocity.zero()
            onGround = false
            jumpQueued = false
            attackCooldown = 0f
            isAttacking = false
        }
        level = saved.level
        maxHp = saved.maxHp
        hp = saved.hp
        gold = saved.gold
        xp = saved.xp
        isDead = saved.isDead
        respawnTimer = saved.respawnTimer
        respawnCount = saved.respawnCount
    }

    private fun adoptPose(saved: PlayerSnapshot) {
        position.set(saved.x, saved.y, saved.z)
        yaw = saved.yaw
    }

    /**
     * Пересчитывает бонусы от предметов, которые игрок держит. Предмет, добавивший
     * здоровья, на столько же подлечивает; без него здоровье не бывает выше максимума.
     */
    fun applyBonuses(defense: Int, damage: Int, hp: Int) {
        this.defense = defense
        damageBonus = damage
        hpBonus = hp
        val newMax = Leveling.maxHp(level) + hp
        if (newMax > maxHp) this.hp += newMax - maxHp
        maxHp = newMax
        if (this.hp > maxHp) this.hp = maxHp
    }

    /** Урон по игроку: защита гасит его, но удар всегда снимает хотя бы 1. Возвращает снятое. */
    fun takeDamage(raw: Int): Int {
        val dealt = maxOf(1, raw - defense)
        hp = maxOf(0, hp - dealt)
        return dealt
    }

    /** Лечение не выше максимума; возвращает то, что реально восстановилось. */
    fun heal(amount: Int): Int {
        val restored = (maxHp - hp).coerceIn(0, amount)
        hp += restored
        return restored
    }

    /** Подбирает монеты, на которые игрок наступил; возвращает подобранное золото. */
    fun pickUpGold(drops: MutableList<GoldDrop>): Int {
        var collected = 0
        drops.removeAll { drop ->
            val dx = drop.position.x - position.x
            val dz = drop.position.z - position.z
            val reached = dx * dx + dz * dz <= GOLD_PICKUP_RANGE * GOLD_PICKUP_RANGE
            if (reached) collected += drop.amount
            reached
        }
        gold += collected
        return collected
    }

    /**
     * Обновляет состояние смерти и возрождения.
     */
    fun updateRespawn(dt: Float) {
        if (isDead) {
            respawnTimer -= dt
            if (respawnTimer <= 0f) {
                // Возрождение
                isDead = false
                hp = maxHp
                position.set(0f, 10f, 0f)
                velocity.set(0f, 0f, 0f)
                respawnTimer = 0f
            }
        } else {
            updateAnimations(dt)
        }
    }

    fun updateAnimations(dt: Float) {
        attackCooldown = (attackCooldown - dt).coerceAtLeast(0f)
        levelUpEffectTime = (levelUpEffectTime - dt).coerceAtLeast(0f)
        if (isAttacking) {
            attackAnimTime += dt
            if (attackAnimTime >= ATTACK_ANIM_DURATION) {
                isAttacking = false
                attackAnimTime = 0f
            }
        }
    }

    fun getAttackAnimProgress(): Float {
        if (!isAttacking) return 0f
        return attackAnimTime / ATTACK_ANIM_DURATION
    }

    /** Прогресс эффекта повышения уровня: 0 — эффекта нет, дальше 0..1. */
    fun getLevelUpEffectProgress(): Float =
        if (levelUpEffectTime <= 0f) 0f else 1f - levelUpEffectTime / LEVEL_UP_EFFECT_TIME

    fun getNearbyDeadEntities(entities: List<game.client.CombatEntity>): List<game.client.CombatEntity> {
        if (isDead) return emptyList()
        val result = mutableListOf<game.client.CombatEntity>()
        val forwardX = kotlin.math.sin(yaw)
        val forwardZ = -kotlin.math.cos(yaw)
        for (entity in entities) {
            if (entity.isDead) continue
            val dx = entity.position.x - position.x
            val dy = entity.position.y - position.y
            val dz = entity.position.z - position.z
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            if (dist > ATTACK_RANGE) continue
            val dot = forwardX * dx + forwardZ * dz
            if (dot > 0f) result.add(entity)
        }
        return result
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

    fun draw(cameraPos: Vector3f) {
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
        if (onGround && !isDead) drawShadow()

        // Анимация Minecraft модели
        updateMinecraftAnimation()
        model.draw()

        // Меч в правой руке
        if (!isDead) {
            val attackProgress = getAttackAnimProgress()
            drawSword(attackProgress)
        }

        // Кольцо повышения уровня расходится под ногами
        if (!isDead) drawLevelUpRing()

        glPopMatrix()

        // Полоски HP/опыта и уровень над головой — повёрнуты к камере, чтобы читаться
        if (!isDead) drawOverHeadBars(cameraPos)
    }

    /** Отрисовка меча в правой руке с анимацией атаки. */
    private fun drawSword(attackProgress: Float) {
        glPushMatrix()
        // Правая рука — пивот в плече
        glTranslatef(
            MinecraftModel.TORSO_W / 2f + MinecraftModel.LIMB_W / 2f,
            MinecraftModel.SHOULDER_Y,
            0f
        )

        // Базовая анимация руки
        val baseArmRotX = when {
            _lastInput.forward || _lastInput.backward || (_lastInput.left xor _lastInput.right) -> {
                -sin(animTime * 8f) * 0.5f
            }
            else -> sin(animTime * 1.5f) * 0.02f
        }

        // Анимация атаки: правая рука машет вперед-вверх
        val attackSwing = if (attackProgress > 0f) {
            val pi = kotlin.math.PI.toFloat()
            // Подъем меча вверх и удар вперед
            if (attackProgress < 0.3f) {
                // Замах — вверх-назад
                -kotlin.math.sin(attackProgress / 0.3f * pi) * 1.5f
            } else {
                // Удар — вперед
                kotlin.math.sin((attackProgress - 0.3f) / 0.7f * pi) * 2.0f
            }
        } else 0f

        glRotatef(baseArmRotX * 180f / kotlin.math.PI.toFloat(), 1f, 0f, 0f)
        glRotatef(attackSwing * 180f / kotlin.math.PI.toFloat(), 0f, 0f, 1f)

        swordModel.draw(attackProgress)

        // Вспышка меча при ударе (в момент пика атаки)
        if (attackProgress > 0.25f && attackProgress < 0.45f) {
            drawSwordSlash()
        }

        glPopMatrix()
    }

    /** Вспышка меча при ударе — белая дуга перед персонажем. */
    private fun drawSwordSlash() {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        glColor4f(1f, 1f, 1f, 0.6f)
        glBegin(GL_TRIANGLES)
        // Простая дуга-вспышка
        for (i in 0 until 8) {
            val angle = i.toFloat() * kotlin.math.PI.toFloat() / 8f
            val r1 = 0.8f
            val r2 = 1.2f
            glVertex3f(kotlin.math.cos(angle) * r1, kotlin.math.sin(angle) * r1, 0.1f)
            glVertex3f(kotlin.math.cos(angle + 0.2f) * r2, kotlin.math.sin(angle + 0.2f) * r2, 0.1f)
            glVertex3f(kotlin.math.cos(angle + 0.4f) * r1, kotlin.math.sin(angle + 0.4f) * r1, 0.1f)
        }
        glEnd()

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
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

    /** Полоски HP и опыта, число уровня над головой; повёрнуты к камере, чтобы читаться с любого ракурса. */
    private fun drawOverHeadBars(cameraPos: Vector3f) {
        val barWidth = 1.2f
        val hpHeight = 0.12f
        val xpHeight = 0.07f
        val hpY = ModelRenderer.totalHeight() + 0.3f
        val xpY = hpY + hpHeight + 0.05f
        val healthPercent = hp.toFloat() / maxHp
        val xpPercent = Leveling.progressToNext(xp)

        glPushMatrix()
        glTranslatef(position.x, position.y, position.z)
        glRotatef(
            kotlin.math.atan2(cameraPos.x - position.x, cameraPos.z - position.z) * 180f / kotlin.math.PI.toFloat(),
            0f, 1f, 0f
        )

        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        // Полоска опыта (золотая) над здоровьем: фон и заполнение
        glColor4f(0f, 0f, 0f, 0.55f)
        barQuad(-barWidth / 2, xpY, barWidth, xpHeight, 0.01f)
        glColor4f(1f, 0.84f, 0f, 0.9f)
        barQuad(-barWidth / 2, xpY, barWidth * xpPercent, xpHeight, 0.02f)

        // Фон полоски здоровья (красный)
        glColor4f(0.6f, 0.1f, 0.1f, 0.9f)
        barQuad(-barWidth / 2, hpY, barWidth, hpHeight, 0.01f)

        // Здоровье (зелёный/жёлтый/красный)
        val hpColor = when {
            healthPercent > 0.6f -> floatArrayOf(0.1f, 0.8f, 0.1f)
            healthPercent > 0.3f -> floatArrayOf(0.9f, 0.8f, 0.1f)
            else -> floatArrayOf(0.9f, 0.2f, 0.2f)
        }
        glColor4f(hpColor[0], hpColor[1], hpColor[2], 0.9f)
        barQuad(-barWidth / 2, hpY, barWidth * healthPercent, hpHeight, 0.02f)

        // Рамки
        glColor4f(0f, 0f, 0f, 0.8f)
        glLineWidth(2f)
        barFrame(-barWidth / 2, xpY, barWidth, xpHeight, 0.01f)
        barFrame(-barWidth / 2, hpY, barWidth, hpHeight, 0.01f)
        glLineWidth(1f)

        // Уровень слева от полосок
        val levelText = level.toString()
        glColor4f(1f, 0.84f, 0f, 0.95f)
        PixelFont.draw(
            levelText,
            -barWidth / 2 - 0.12f - PixelFont.width(levelText, LEVEL_TEXT_PIXEL),
            hpY + (hpHeight - PixelFont.HEIGHT * LEVEL_TEXT_PIXEL) / 2f,
            LEVEL_TEXT_PIXEL
        )

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)

        glPopMatrix()
    }

    /** Залитый прямоугольник полоски: (x, y) — левый нижний угол. */
    private fun barQuad(x: Float, y: Float, w: Float, h: Float, z: Float) {
        glBegin(GL_QUADS)
        glVertex3f(x, y, z)
        glVertex3f(x + w, y, z)
        glVertex3f(x + w, y + h, z)
        glVertex3f(x, y + h, z)
        glEnd()
    }

    /** Рамка-контур полоски. */
    private fun barFrame(x: Float, y: Float, w: Float, h: Float, z: Float) {
        glBegin(GL_LINE_LOOP)
        glVertex3f(x - 0.005f, y - 0.005f, z)
        glVertex3f(x + w + 0.005f, y - 0.005f, z)
        glVertex3f(x + w + 0.005f, y + h + 0.005f, z)
        glVertex3f(x - 0.005f, y + h + 0.005f, z)
        glEnd()
    }

    /** Золотое кольцо под ногами: расходится и тает при повышении уровня. */
    private fun drawLevelUpRing() {
        val progress = getLevelUpEffectProgress()
        if (progress <= 0f) return

        val alpha = (1f - progress) * 0.9f
        val radius = 0.4f + progress * 1.3f

        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)

        // Мягкое пятно внутри кольца
        glColor4f(1f, 0.85f, 0.25f, alpha * 0.2f)
        glBegin(GL_TRIANGLE_FAN)
        glVertex3f(0f, 0.03f, 0f)
        for (i in 0..24) {
            val angle = i.toFloat() * 2f * kotlin.math.PI.toFloat() / 24f
            glVertex3f(kotlin.math.cos(angle) * radius, 0.03f, kotlin.math.sin(angle) * radius)
        }
        glEnd()

        // Само кольцо
        glColor4f(1f, 0.84f, 0.1f, alpha)
        glLineWidth(2f)
        glBegin(GL_LINE_LOOP)
        for (i in 0..24) {
            val angle = i.toFloat() * 2f * kotlin.math.PI.toFloat() / 24f
            glVertex3f(kotlin.math.cos(angle) * radius, 0.04f, kotlin.math.sin(angle) * radius)
        }
        glEnd()
        glLineWidth(1f)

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
