package game.client

import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.atan2

/**
 * Боевая сущность (крип) на клиенте.
 * Отрисовывается как маленький зелёный куб с полоской HP.
 */
class CombatEntity {
    var position = Vector3f(0f, 0f, 0f)
    var yaw = 0f
    var type = "creep"
    var hp = 0
    var maxHp = 0
    var isDead = false
    var deathTime = 0f

    // AI состояние
    private var aiState = AIState.IDLE
    private var aiTimer = 0f
    private var wanderTarget = Vector3f(0f, 0f, 0f)
    private var attackCooldown = 0f
    private var lastKnownPlayerPos = Vector3f(0f, 0f, 0f)
    var rng = kotlin.random.Random.Default

    companion object {
        const val CREEP_WIDTH = 0.5f
        const val CREEP_HEIGHT = 0.6f
        const val CREEP_DEPTH = 0.5f
        const val RESPAWN_TIME = 15f
        const val MOVE_SPEED = 2.5f
        const val CHASE_RANGE = 8f
        const val ATTACK_RANGE = 1.5f
        const val ATTACK_DAMAGE = 10
        const val WANDER_RANGE = 5f
        const val LOSE_PLAYER_RANGE = 12f

        // Размер «пикселя» цифр урона в мировых единицах (рост крипа — 0.6)
        private const val DAMAGE_TEXT_PIXEL = 0.04f
        private const val GLYPH_W = 3
        private const val GLYPH_H = 5

        // Пиксельный шрифт 3×5 для чисел урона: строка — битовая маска столбцов, старший бит — левый
        private val GLYPHS = mapOf(
            '-' to intArrayOf(0b000, 0b000, 0b111, 0b000, 0b000),
            '0' to intArrayOf(0b111, 0b101, 0b101, 0b101, 0b111),
            '1' to intArrayOf(0b010, 0b110, 0b010, 0b010, 0b111),
            '2' to intArrayOf(0b111, 0b001, 0b111, 0b100, 0b111),
            '3' to intArrayOf(0b111, 0b001, 0b111, 0b001, 0b111),
            '4' to intArrayOf(0b101, 0b101, 0b111, 0b001, 0b001),
            '5' to intArrayOf(0b111, 0b100, 0b111, 0b001, 0b111),
            '6' to intArrayOf(0b111, 0b100, 0b111, 0b101, 0b111),
            '7' to intArrayOf(0b111, 0b001, 0b001, 0b010, 0b010),
            '8' to intArrayOf(0b111, 0b101, 0b111, 0b101, 0b111),
            '9' to intArrayOf(0b111, 0b101, 0b111, 0b001, 0b111),
        )
    }

    var respawnTimer = RESPAWN_TIME

    // Числа урона над крипом
    private var damageNumbers = mutableListOf<DamageNumber>()

    data class DamageNumber(val value: Int, var time: Float, var yOffset: Float)

    fun addDamageNumber(damage: Int) {
        damageNumbers.add(DamageNumber(damage, 0f, 0f))
    }

    enum class AIState {
        IDLE,
        WANDER,
        CHASE,
        ATTACK
    }

    fun update(dt: Float, playerPos: Vector3f? = null) {
        // Числа урона обновляются и у мёртвого крипа: иначе последний удар
        // замирает над трупом, пока крип не перестаёт рисоваться
        val updated = mutableListOf<DamageNumber>()
        for (dn in damageNumbers) {
            val newTime = dn.time + dt
            if (newTime < 1f) {
                updated.add(dn.copy(time = newTime, yOffset = dn.yOffset + dt * 0.5f))
            }
        }
        damageNumbers.clear()
        damageNumbers.addAll(updated)

        if (isDead) {
            deathTime += dt
            // Через RESPAWN_TIME секунд крип возрождается
            if (deathTime >= RESPAWN_TIME) {
                isDead = false
                hp = maxHp
                deathTime = 0f
                aiState = AIState.IDLE
                aiTimer = 0f
                damageNumbers.clear()
            }
            return
        }

        // Обновляем кулдаун атаки
        if (attackCooldown > 0f) {
            attackCooldown -= dt
            if (attackCooldown < 0f) attackCooldown = 0f
        }

        // Обновляем AI таймер
        if (aiTimer > 0f) {
            aiTimer -= dt
        }

        // Получаем позицию игрока
        val pp = playerPos ?: return

        // Обновляем последнее известное положение игрока
        val distToPlayer = kotlin.math.sqrt(
            (position.x - pp.x) * (position.x - pp.x) +
            (position.z - pp.z) * (position.z - pp.z)
        )

        when (aiState) {
            AIState.IDLE -> {
                // Если игрок рядом — начинаем преследование
                if (distToPlayer < CHASE_RANGE) {
                    aiState = AIState.CHASE
                    lastKnownPlayerPos.set(pp)
                    aiTimer = 0f
                } else {
                // Иначе через случайное время начинаем патрулирование
                if (aiTimer <= 0f) {
                    aiState = AIState.WANDER
                    generateWanderTarget()
                    aiTimer = 2f + (rng.nextFloat() * 3f)
                }
                }
            }
            AIState.WANDER -> {
                // Двигаемся к цели патрулирования
                val dx = wanderTarget.x - position.x
                val dz = wanderTarget.z - position.z
                val dist = kotlin.math.sqrt(dx * dx + dz * dz)

                if (dist > 0.1f && aiTimer > 0f) {
                    val speed = MOVE_SPEED * 0.5f * dt
                    position.x += (dx / dist) * speed
                    position.z += (dz / dist) * speed
                    yaw = kotlin.math.atan2(dx, dz)
                }

                // Если игрок появился рядом — прерываем патруль
                if (distToPlayer < CHASE_RANGE) {
                    aiState = AIState.CHASE
                    lastKnownPlayerPos.set(pp)
                } else if (aiTimer <= 0f) {
                    // Время патруля вышло — возвращаемся к бездействию
                    aiState = AIState.IDLE
                    aiTimer = 1f + (rng.nextFloat() * 2f)
                }
            }
            AIState.CHASE -> {
                // Запоминаем позицию игрока
                lastKnownPlayerPos.set(pp)

                if (distToPlayer < ATTACK_RANGE) {
                    // Игрок в зоне атаки — атакуем
                    aiState = AIState.ATTACK
                    aiTimer = 0.5f
                } else if (distToPlayer > LOSE_PLAYER_RANGE) {
                    // Игрок слишком далеко — теряем его
                    aiState = AIState.IDLE
                    aiTimer = 3f
                } else {
                    // Преследуем игрока
                    val dx = pp.x - position.x
                    val dz = pp.z - position.z
                    val dist = kotlin.math.sqrt(dx * dx + dz * dz)

                    if (dist > 0.1f) {
                        val speed = MOVE_SPEED * dt
                        position.x += (dx / dist) * speed
                        position.z += (dz / dist) * speed
                        yaw = kotlin.math.atan2(dx, dz)
                    }
                }
            }
            AIState.ATTACK -> {
                // Атакуем игрока
                if (distToPlayer > ATTACK_RANGE * 1.5f) {
                    // Игрок ушёл — продолжаем преследование
                    aiState = AIState.CHASE
                    aiTimer = 0f
                } else if (attackCooldown <= 0f) {
                    // Наносим урон игроку
                    attackCooldown = 1.0f
                    // Атака наносит урон — в реальной игре отправлялось бы на сервер
                }

                // Поворачиваемся к игроку
                val dx = pp.x - position.x
                val dz = pp.z - position.z
                yaw = kotlin.math.atan2(dx, dz)
            }
        }
    }

    private fun generateWanderTarget() {
        val angle = rng.nextFloat() * 2f * kotlin.math.PI.toFloat()
        val dist = rng.nextFloat() * WANDER_RANGE
        wanderTarget.set(
            position.x + kotlin.math.cos(angle) * dist,
            0f,
            position.z + kotlin.math.sin(angle) * dist
        )
    }

    /**
     * Проверяет, может ли крип атаковать игрока.
     * Возвращает урон, если атака возможна.
     */
    fun tryAttack(player: Player): Int {
        if (isDead || attackCooldown > 0f) return 0
        val dist = kotlin.math.sqrt(
            (position.x - player.position.x) * (position.x - player.position.x) +
            (position.z - player.position.z) * (position.z - player.position.z)
        )
        if (dist <= ATTACK_RANGE) {
            attackCooldown = 1.0f
            return ATTACK_DAMAGE
        }
        return 0
    }

    fun draw(cameraPos: Vector3f) {
        if (isDead && deathTime > 1f) return // Не рисуем сразу после смерти

        glPushMatrix()
        glTranslatef(position.x, position.y, position.z)
        glRotatef(-yaw * 180f / PI.toFloat(), 0f, 1f, 0f)

        if (isDead) {
            // Мёртвый крип — тёмный, полупрозрачный
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glColor4f(0.3f, 0.1f, 0.1f, 0.5f)
            drawBox(-CREEP_WIDTH / 2, 0f, -CREEP_DEPTH / 2, CREEP_WIDTH, 0.1f, CREEP_DEPTH, 0.3f, 0.1f, 0.1f)
            glColor4f(1f, 1f, 1f, 1f)
            glDisable(GL_BLEND)
        } else {
            // Живой крип — зелёный
            drawCreepBody()
            // Полоска HP над крипом
            drawHealthBar()
        }

        glPopMatrix()

        // Числа урона
        drawDamageNumbers(cameraPos)
    }

    private fun drawCreepBody() {
        // Тело — зелёный куб
        val r = 0.25f
        val g = 0.6f
        val b = 0.2f
        drawBox(
            -CREEP_WIDTH / 2, CREEP_HEIGHT / 2, -CREEP_DEPTH / 2,
            CREEP_WIDTH, CREEP_HEIGHT, CREEP_DEPTH,
            r, g, b
        )

        // Глаза — белые точки
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glColor4f(1f, 0.2f, 0.2f, 1f) // красные глаза
        val eyeZ = CREEP_DEPTH / 2 + 0.001f
        glBegin(GL_QUADS)
        glVertex3f(-0.1f, 0.35f, eyeZ)
        glVertex3f(0f, 0.35f, eyeZ)
        glVertex3f(0f, 0.45f, eyeZ)
        glVertex3f(-0.1f, 0.45f, eyeZ)
        glVertex3f(0.1f, 0.35f, eyeZ)
        glVertex3f(0.2f, 0.35f, eyeZ)
        glVertex3f(0.2f, 0.45f, eyeZ)
        glVertex3f(0.1f, 0.45f, eyeZ)
        glEnd()
        glDisable(GL_BLEND)

        glColor4f(1f, 1f, 1f, 1f)
    }

    private fun drawHealthBar() {
        val barWidth = 0.8f
        val barHeight = 0.08f
        val barY = CREEP_HEIGHT + 0.2f
        val barZ = 0f
        val healthPercent = hp.toFloat() / maxHp

        glPushMatrix()
        glTranslatef(0f, barY, barZ)

        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        // Фон полоски (красный)
        glColor4f(0.6f, 0.1f, 0.1f, 0.9f)
        glBegin(GL_QUADS)
        glVertex3f(-barWidth / 2, 0f, 0.01f)
        glVertex3f(barWidth / 2, 0f, 0.01f)
        glVertex3f(barWidth / 2, barHeight, 0.01f)
        glVertex3f(-barWidth / 2, barHeight, 0.01f)
        glEnd()

        // Здоровье (зелёный)
        glColor4f(0.1f, 0.8f, 0.1f, 0.9f)
        glBegin(GL_QUADS)
        glVertex3f(-barWidth / 2, 0f, 0.01f)
        glVertex3f(-barWidth / 2 + barWidth * healthPercent, 0f, 0.01f)
        glVertex3f(-barWidth / 2 + barWidth * healthPercent, barHeight, 0.01f)
        glVertex3f(-barWidth / 2, barHeight, 0.01f)
        glEnd()

        // Рамка
        glColor4f(0f, 0f, 0f, 0.8f)
        glLineWidth(2f)
        glBegin(GL_LINE_LOOP)
        glVertex3f(-barWidth / 2, -0.005f, 0.01f)
        glVertex3f(barWidth / 2, -0.005f, 0.01f)
        glVertex3f(barWidth / 2, barHeight + 0.005f, 0.01f)
        glVertex3f(-barWidth / 2, barHeight + 0.005f, 0.01f)
        glEnd()
        glLineWidth(1f)

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)

        glPopMatrix()
    }

    private fun drawDamageNumbers(cameraPos: Vector3f) {
        if (damageNumbers.isEmpty()) return

        glPushMatrix()
        glTranslatef(position.x, CREEP_HEIGHT + 0.5f, position.z)
        // Поворот к камере: вместе с крипом числа стоят боком к игроку и видны с ребра
        val toCameraYaw = atan2(cameraPos.x - position.x, cameraPos.z - position.z) * 180f / PI.toFloat()
        glRotatef(toCameraYaw, 0f, 1f, 0f)

        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        for (dn in damageNumbers) {
            val alpha = 1f - dn.time
            if (alpha <= 0f) continue

            val text = "-${dn.value}"
            val textWidth = text.length * (GLYPH_W + 1) * DAMAGE_TEXT_PIXEL - DAMAGE_TEXT_PIXEL

            // Красное число урона
            glColor4f(1f, 0.2f, 0.2f, alpha)
            drawPixelText(text, -textWidth / 2f, dn.yOffset)
        }

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
        glPopMatrix()
    }

    /** Пиксельный шрифт 3×5: (x, y) — левый нижний угол, пиксель — DAMAGE_TEXT_PIXEL мировых единиц. */
    private fun drawPixelText(text: String, x: Float, y: Float) {
        glBegin(GL_QUADS)
        var cursorX = x
        for (ch in text) {
            val rows = GLYPHS[ch] ?: continue
            for ((row, bits) in rows.withIndex()) {
                for (col in 0 until GLYPH_W) {
                    if (bits and (1 shl (GLYPH_W - 1 - col)) == 0) continue
                    val px = cursorX + col * DAMAGE_TEXT_PIXEL
                    val py = y + (GLYPH_H - 1 - row) * DAMAGE_TEXT_PIXEL
                    glVertex2f(px, py)
                    glVertex2f(px + DAMAGE_TEXT_PIXEL, py)
                    glVertex2f(px + DAMAGE_TEXT_PIXEL, py + DAMAGE_TEXT_PIXEL)
                    glVertex2f(px, py + DAMAGE_TEXT_PIXEL)
                }
            }
            // Между символами один пустой столбец
            cursorX += (GLYPH_W + 1) * DAMAGE_TEXT_PIXEL
        }
        glEnd()
    }

    private fun drawBox(cx: Float, cy: Float, cz: Float, w: Float, h: Float, d: Float, r: Float, g: Float, b: Float) {
        val x1 = cx - w / 2
        val x2 = cx + w / 2
        val y1 = cy - h / 2
        val y2 = cy + h / 2
        val z1 = cz - d / 2
        val z2 = cz + d / 2

        glBegin(GL_QUADS)
        // Передняя грань
        glColor3f(r * 1.0f, g * 1.0f, b * 1.0f)
        glVertex3f(x1, y1, z2); glVertex3f(x2, y1, z2); glVertex3f(x2, y2, z2); glVertex3f(x1, y2, z2)
        // Задняя грань
        glColor3f(r * 0.7f, g * 0.7f, b * 0.7f)
        glVertex3f(x2, y1, z1); glVertex3f(x1, y1, z1); glVertex3f(x1, y2, z1); glVertex3f(x2, y2, z1)
        // Верхняя грань
        glColor3f(r * 1.2f, g * 1.2f, b * 1.2f)
        glVertex3f(x1, y2, z2); glVertex3f(x2, y2, z2); glVertex3f(x2, y2, z1); glVertex3f(x1, y2, z1)
        // Нижняя грань
        glColor3f(r * 0.5f, g * 0.5f, b * 0.5f)
        glVertex3f(x1, y1, z1); glVertex3f(x2, y1, z1); glVertex3f(x2, y1, z2); glVertex3f(x1, y1, z2)
        // Правая грань
        glColor3f(r * 0.85f, g * 0.85f, b * 0.85f)
        glVertex3f(x2, y1, z2); glVertex3f(x2, y1, z1); glVertex3f(x2, y2, z1); glVertex3f(x2, y2, z2)
        // Левая грань
        glColor3f(r * 0.65f, g * 0.65f, b * 0.65f)
        glVertex3f(x1, y1, z1); glVertex3f(x1, y1, z2); glVertex3f(x1, y2, z2); glVertex3f(x1, y2, z1)
        glEnd()
    }
}
