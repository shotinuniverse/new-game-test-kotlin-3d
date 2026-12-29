package game.client

import game.shared.EntitySnapshot
import game.shared.CreepNavigation
import game.shared.CreepCamp
import game.shared.BanditArms
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.Weapon
import game.shared.CombatRules
import game.shared.StealthRules
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.glfwGetTime
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.atan2

/**
 * Боевая сущность (крип) на клиенте.
 * Отрисовывается как маленький зелёный куб с полоской HP.
 */
class CombatEntity {
    var lootGold = 0
    var looted = false
    var guardian = false
        private set
    var bandit = false
        private set
    private var arms = BanditArms()
    private var weapon = Weapon.SWORD
    private var drawLeft = 0f
    private var staggerLeft = 0f
    fun stagger() {
        staggerLeft = CombatRules.STAGGER_SECONDS
        swing = 0f
    }

    private var swing = 0f
    private var banditStride = 0f
    private val banditModel by lazy { SkeletalModel().apply { wardrobe = game.shared.Wardrobe().select(game.shared.Outfit.STEALTH) } }
    private var windup = false
    private var windupLeft = 0f
    var windupAt = 0L
        private set
    private val windupDuration get() = if (guardian) CombatRules.GUARDIAN_WINDUP_SECONDS else CombatRules.WINDUP_SECONDS
    private val windupProgress get() = (1f - windupLeft / windupDuration).coerceIn(0f, 1f)

    private fun beginSwing(now: Long) {
        windup = true
        windupAt = now
        windupLeft = windupDuration
    }

    private fun finishSwing() {
        windup = false
        swing = 0.28f
    }
    private val home = Vector3f()

    private var cityWorld = false

    fun spawn(slot: CreepCamp.Spawn, cityWorld: Boolean = false) {
        this.cityWorld = cityWorld
        navigation = CreepNavigation(cityWorld = cityWorld)
        navigation.reset()
        guardian = slot.id == game.shared.Laboratory.GUARDIAN
        bandit = slot == Flintlock.bandit
        home.set(slot.x, if (cityWorld) game.shared.CityTerrain.walkingHeight(slot.x,slot.z) else 0f, slot.z)
        position.set(home)
        maxHp = if (bandit) Flintlock.BANDIT_HP else CreepCamp.HP
        hp = maxHp
    }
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
    /** Сколько секунд враг ещё помнит замеченного героя, уже потеряв его из виду. */
    private var alertLeft = 0f
    private var wanderTarget = Vector3f(0f, 0f, 0f)
    private var attackCooldown = 0f
    private var lastKnownPlayerPos = Vector3f(0f, 0f, 0f)
    var rng = kotlin.random.Random.Default

    companion object {
        const val CREEP_WIDTH = 0.5f
        const val CREEP_HEIGHT = 0.6f
        const val CREEP_DEPTH = 0.5f
        const val RESPAWN_TIME = CreepCamp.RESPAWN_SECONDS.toFloat()
        const val MOVE_SPEED = CombatRules.CREEP_SPEED
        const val CHASE_RANGE = 8f
        const val ATTACK_RANGE = CombatRules.CREEP_ATTACK_RANGE
        const val ATTACK_DAMAGE = CombatRules.CREEP_ATTACK_DAMAGE
        const val WANDER_RANGE = 1.25f
        const val LOSE_PLAYER_RANGE = 12f

        // Размер «пикселя» цифр урона в мировых единицах (рост крипа — 0.6)
        private const val DAMAGE_TEXT_PIXEL = 0.04f

        const val GOLD_REWARD = CombatRules.CREEP_GOLD_REWARD
        const val XP_REWARD = CombatRules.CREEP_XP_REWARD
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

    fun applyServerState(saved: EntitySnapshot) {
        guardian = saved.id == game.shared.Laboratory.GUARDIAN
        bandit = saved.type == Flintlock.BANDIT_TYPE
        changeWeapon(saved.weapon)
        if (saved.windup && !windup) beginSwing(0L)
        if (bandit && saved.windup && saved.attackProgress >= 0f)
            windupLeft = minOf(windupLeft, windupDuration * (1f - saved.attackProgress.coerceIn(0f, 1f)))
        if (!saved.windup && windup) finishSwing()
        if (isDead != saved.isDead) deathTime = 0f
        if (bandit && !saved.isDead && position.distanceSquared(saved.x, saved.y, saved.z) > 0.003f) banditStride = 0.22f
        position.set(saved.x, saved.y, saved.z)
        yaw = saved.yaw
        hp = saved.hp
        maxHp = saved.maxHp
        isDead = saved.isDead
    }

    fun updateVisuals(dt: Float) {
        drawLeft = (drawLeft - dt).coerceAtLeast(0f)
        staggerLeft = (staggerLeft - dt).coerceAtLeast(0f)
        if (windup) windupLeft = (windupLeft - dt).let { if (it < 0.00001f) 0f else it }
        swing = (swing - dt).coerceAtLeast(0f)
        banditStride = (banditStride - dt).coerceAtLeast(0f)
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
        if (isDead) deathTime += dt
    }

    /** Враг ещё не заметил героя: только тогда удар со спины будет скрытым. */
    fun isUnaware(): Boolean = alertLeft <= 0f && !windup

    /** Замечает героя после удара или шума, разворачивается к нему и запоминает его. */
    fun alert(playerPos: Vector3f) {
        if (isDead) return
        alertLeft = StealthRules.ALERT_MEMORY_SECONDS
        yaw = atan2(playerPos.x - position.x, playerPos.z - position.z)
        if (aiState == AIState.IDLE || aiState == AIState.WANDER) aiState = AIState.CHASE
        aiTimer = 0f
    }

    private fun perceives(playerPos: Vector3f, detectionRange: Float, crouching: Boolean): Boolean {
        val dx = playerPos.x - position.x
        val dz = playerPos.z - position.z
        val dist = kotlin.math.sqrt(dx * dx + dz * dz)
        // В одиночной игре yaw крипа — направление на цель: (sin yaw, cos yaw).
        return StealthRules.notices(
            kotlin.math.sin(yaw), kotlin.math.cos(yaw), dx, dz, dist, detectionRange, crouching,
        )
    }

    fun update(dt: Float, playerPos: Vector3f? = null, detectionRange: Float = CHASE_RANGE, crouching: Boolean = false) {
        updateVisuals(dt)
        if (staggerLeft > 0f) return
        if (windup && !isDead) return
        if (isDead) windup = false
        if (isDead) {
            // Через RESPAWN_TIME секунд крип возрождается
            if (deathTime >= RESPAWN_TIME) {
                isDead = false
                looted = false
                lootGold = 0
                navigation.reset()
                position.set(home)
                yaw = 0f
                attackCooldown = 0f
                hp = maxHp
                if (bandit) {
                    arms = BanditArms()
                    changeWeapon(Weapon.SWORD)
                }
                deathTime = 0f
                aiState = AIState.IDLE
                aiTimer = 0f
                alertLeft = 0f
                damageNumbers.clear()
            }
            return
        }

        // Память о замеченном игроке тает, если тот снова скрылся из виду.
        alertLeft = (alertLeft - dt).coerceAtLeast(0f)
        // Обновляем кулдаун атаки
        if (bandit) return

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

        val distToPlayer = kotlin.math.sqrt(
            (position.x - pp.x) * (position.x - pp.x) +
            (position.z - pp.z) * (position.z - pp.z)
        )
        val perceived = perceives(pp, detectionRange, crouching)
        if (perceived) alertLeft = StealthRules.ALERT_MEMORY_SECONDS

        when (aiState) {
            AIState.IDLE -> {
                // Если игрок попал в поле зрения — начинаем преследование
                if (perceived) {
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
                    moveToward(wanderTarget.x,wanderTarget.z,speed)
                }

                // Если игрок появился в поле зрения — прерываем патруль
                if (perceived) {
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

                if (!perceived && alertLeft <= 0f) {
                    // Память кончилась, а игрок снова скрылся — возвращаемся к дому.
                    aiState = AIState.WANDER
                    wanderTarget.set(home)
                    aiTimer = 1f
                } else if (distToPlayer < ATTACK_RANGE && navigation.canReach(position.x,position.z,pp.x,pp.z)) {
                    // Игрок в зоне атаки — атакуем
                    aiState = AIState.ATTACK
                    aiTimer = 0.5f
                } else if (distToPlayer > LOSE_PLAYER_RANGE) {
                    // Игрок слишком далеко — теряем его
                    aiState = AIState.WANDER
                    wanderTarget.set(home)
                    aiTimer = LOSE_PLAYER_RANGE / MOVE_SPEED + 6f
                } else {
                    // Преследуем игрока
                    val dx = pp.x - position.x
                    val dz = pp.z - position.z
                    val dist = kotlin.math.sqrt(dx * dx + dz * dz)

                    if (dist > 0.1f) {
                        val speed = MOVE_SPEED * dt
                        moveToward(pp.x,pp.z,speed)
                    }
                }
            }
            AIState.ATTACK -> {
                // Атакуем игрока
                if ((!perceived && alertLeft <= 0f) || distToPlayer > ATTACK_RANGE * 1.5f ||
                    !navigation.canReach(position.x,position.z,pp.x,pp.z)) {
                    // Игрок ушёл — продолжаем преследование
                    aiState = AIState.CHASE
                    aiTimer = 0f
                } else {
                    // Поворачиваемся к игроку
                    val dx = pp.x - position.x
                    val dz = pp.z - position.z
                    yaw = kotlin.math.atan2(dx, dz)
                }
            }
        }
    }

    private fun changeWeapon(next: Weapon) {
        if (weapon != next) {
            weapon = next
            drawLeft = Flintlock.DRAW_SECONDS
        }
    }

    fun feet() = ShotPoint(position.x, position.y, position.z)

    fun actArmed(
        dt: Float, player: Player, detectionRange: Float, now: Long, crouching: Boolean = false,
    ): BanditArms.Action {
        if (staggerLeft > 0f) return BanditArms.Action.WAIT
        if (windup) return if (windupLeft == 0f) BanditArms.Action.SWING else BanditArms.Action.WAIT
        val origin = Flintlock.muzzle(feet())
        val target = player.feet().let { it.copy(y = it.y + 1.05f) }
        val distance = position.distance(player.position)
        val perceived = !player.isDead && perceives(player.position, detectionRange, crouching)
        if (perceived) alertLeft = StealthRules.ALERT_MEMORY_SECONDS
        val active = !player.isDead && (perceived || alertLeft > 0f)
        val action = arms.update(dt, if (active) distance else Float.POSITIVE_INFINITY,
            active && Flintlock.clearLine(origin, target))
        changeWeapon(arms.weapon)
        if (active) yaw = atan2(player.position.x - position.x, position.z - player.position.z)
        if (action == BanditArms.Action.APPROACH) {
            val destination = if (active) player.position else home
            val beforeX = position.x
            val beforeZ = position.z
            moveToward(destination.x, destination.z, MOVE_SPEED * dt)
            if (beforeX != position.x || beforeZ != position.z) banditStride = 0.22f
        }
        if (action == BanditArms.Action.SWING) {
            beginSwing(now)
            return BanditArms.Action.WAIT
        }
        return action
    }

    private fun generateWanderTarget() {
        val angle = rng.nextFloat() * 2f * kotlin.math.PI.toFloat()
        val dist = rng.nextFloat() * WANDER_RANGE
        wanderTarget.set(
            home.x + kotlin.math.cos(angle) * dist,
            0f,
            home.z + kotlin.math.sin(angle) * dist
        )
    }

    /**
     * Проверяет, может ли крип атаковать игрока.
     * Возвращает урон, если атака возможна.
     */
    private var navigation = CreepNavigation()

    private fun moveToward(x: Float, z: Float, speed: Float) {
        val (nextX,nextZ) = navigation.step(position.x,position.z,x,z,speed)
        if (nextX != position.x || nextZ != position.z)
            yaw = atan2(nextX-position.x,nextZ-position.z)
        position.x = nextX
        position.z = nextZ
    }

    fun tryAttack(player: Player, now: Long): Int {
        if (isDead || staggerLeft > 0f || attackCooldown > 0f) return 0
        val dist = kotlin.math.sqrt(
            (position.x - player.position.x) * (position.x - player.position.x) +
            (position.z - player.position.z) * (position.z - player.position.z)
        )
        val inReach = if (bandit) Flintlock.bladeClear(feet(), player.feet())
            else navigation.canReach(position.x, position.z, player.position.x, player.position.z)
        if (windup) {
            if (windupLeft > 0f) return 0
            finishSwing()
            if (!bandit) attackCooldown = CombatRules.CREEP_ATTACK_COOLDOWN
            val reach = when {
                guardian -> CombatRules.GUARDIAN_STRIKE_RANGE
                bandit -> CombatRules.BANDIT_REACH
                else -> ATTACK_RANGE
            }
            return if (!player.isDead && inReach && dist <= reach) CombatRules.creepHitDamage(guardian) else 0
        }
        if (!bandit && dist <= ATTACK_RANGE && inReach) {
            yaw = atan2(player.position.x - position.x, position.z - player.position.z)
            beginSwing(now)
        }
        return 0
    }

    fun drawBody() {
        if (isDead && deathTime > 1f) return // Не рисуем сразу после смерти

        glPushMatrix()
        glTranslatef(position.x, position.y, position.z)
        if (staggerLeft > 0f) {
            val kick = kotlin.math.sin(PI.toFloat() * staggerLeft / CombatRules.STAGGER_SECONDS)
            glRotatef(22f * kick, kotlin.math.cos(yaw), 0f, kotlin.math.sin(yaw))
        }
        glRotatef(-yaw * 180f / PI.toFloat() + if (bandit) 180f else 0f, 0f, 1f, 0f)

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
            if (bandit) drawBandit() else drawCreepBody()
        }

        glPopMatrix()

    }

    fun drawOverhead(cameraPos: Vector3f) {
        if (isDead && deathTime > 1f) return
        if (!isDead) {
            glPushMatrix()
            glTranslatef(position.x, position.y, position.z)
            glRotatef(atan2(cameraPos.x - position.x, cameraPos.z - position.z) * 180f / PI.toFloat(), 0f, 1f, 0f)
            drawHealthBar()
            glPopMatrix()
        }
        drawDamageNumbers(cameraPos)
    }

    private fun drawBandit() {
        val model = banditModel
        val phase = glfwGetTime().toFloat() * 8f
        val gait = if (banditStride > 0f) SkeletalAnimator.State.WALK else SkeletalAnimator.State.IDLE
        SkeletalAnimator.animate(model, gait, phase, 0f)
        if (weapon == Weapon.SWORD) {
            // Keyframe 0.29 raises the blade, 0.50 makes contact.
            val phaseOfCut = when {
                windup -> windupProgress * 0.5f
                swing > 0f -> 1f - 0.5f * swing / 0.28f
                else -> 0f
            }
            SkeletalAnimator.attack(model, phaseOfCut)
        }
        SkeletalAnimator.readyWeapon(model, weapon, 1f - drawLeft / Flintlock.DRAW_SECONDS, false, 0f)
        SkeletalAnimator.draw(model, if (weapon == Weapon.PISTOL) PistolModel::draw else SwordModel::draw)
    }

    private fun drawCreepBody() {
        val sway = kotlin.math.sin(glfwGetTime().toFloat() * 6f + position.x) * 0.04f
        glPushMatrix()
        glTranslatef(0f, sway + 0.04f, 0f)
        glRotatef(sway * 90f, 0f, 0f, 1f)
        if (windup) {
            val t = windupProgress
            val lean = if (t < 0.7f) -32f * t else -22.4f + 135f * (t - 0.7f)
            glRotatef(lean, 1f, 0f, 0f)
        } else if (swing > 0f) glRotatef(18f * swing / 0.28f, 1f, 0f, 0f)
        ObjModels.draw(ObjModels.Asset.CREEP)
        if (windup) {
            glColor3f(1f,0.48f,0.13f)
            glBegin(GL_LINE_LOOP)
            for (i in 0..23) {
                val a = i * PI.toFloat()/12f
                glVertex3f(kotlin.math.cos(a)*0.62f,1.65f,kotlin.math.sin(a)*0.62f)
            }
            glEnd()
        }
        glPopMatrix()
    }

    private fun drawHealthBar() {
        val barWidth = 0.8f
        val barHeight = 0.08f
        val barY = if (bandit) 1.53f else CREEP_HEIGHT + 0.48f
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
        glTranslatef(position.x, position.y + CREEP_HEIGHT + 0.5f, position.z)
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

            // Красное число урона
            glColor4f(1f, 0.2f, 0.2f, alpha)
            PixelFont.draw(text, -PixelFont.width(text, DAMAGE_TEXT_PIXEL) / 2f, dn.yOffset, DAMAGE_TEXT_PIXEL)
        }

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
        glPopMatrix()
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
