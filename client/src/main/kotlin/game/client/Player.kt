package game.client

import game.shared.Leveling
import game.shared.Weapon
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.PlayerSnapshot
import game.shared.Terrain
import game.shared.CityTerrain
import game.shared.CityBuildings
import game.shared.WorldCollision
import game.shared.WorldRules
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.StaminaRules
import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.WoundRules
import game.shared.Wounds
import game.shared.HorseRules
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.sin
import kotlin.math.roundToInt

class Player {
    var cityWorld = false
    private fun ground(x: Float, z: Float) =
        if (cityWorld) CityTerrain.walkingHeight(x,z) else Terrain.walkingHeight(x,z)
    private val limit get() = if (cityWorld) 3200f else WorldCollision.MAP_LIMIT

    companion object {
        private val sceneryBoxes = (WorldCollision.trees + WorldCollision.tents + WorldCollision.buildingWalls +
            WorldCollision.townSolids + WorldCollision.stable).map {
            CollisionBox(it.minX, it.maxX, it.minY, it.maxY, it.minZ, it.maxZ)
        }
        const val PLAYER_WIDTH = 0.4f
        const val PLAYER_HEIGHT = 1.0f
        const val GRAVITY = -20f
        const val JUMP_FORCE = 8.0f
        const val MOVE_SPEED = WorldCollision.WALK_SPEED
        const val SPRINT_MULTIPLIER = WorldCollision.SPRINT_MULTIPLIER
        const val INTERACTION_RANGE = WorldRules.INTERACTION_RANGE
        const val CYLINDER_SLICES = 16
        const val ATTACK_RANGE = CombatRules.PLAYER_ATTACK_RANGE
        const val ATTACK_COOLDOWN = WorldRules.ATTACK_COOLDOWN
        // То же правило, что и на сервере, — см. Leveling.RESPAWN_SECONDS
        const val RESPAWN_TIME = Leveling.RESPAWN_SECONDS
        // Монету подбираем, подойдя вплотную
        const val GOLD_PICKUP_RANGE = 1.3f
        const val MISFIRE_ANIMATION_SECONDS = 0.62f

        // Здоровье и урон растут с уровнем — правила в game.shared.Leveling
        const val LEVEL_UP_EFFECT_TIME = 1.5f
        private const val LEVEL_TEXT_PIXEL = 0.05f
        /** Наибольший перенос за одну проверку столкновений: тонкие стены не проскакиваются. */
        private const val MAX_COLLISION_STEP = 0.12f
        // Maximum terrain drop followed per horizontal metre, capped for long frames.
        private const val MAX_GROUND_SLOPE = 1.5f
        private const val MAX_GROUND_SNAP = 0.35f
        private const val PREDICTION_GRACE_SECONDS = 0.4f
        private const val DODGE_ACK_TIMEOUT_SECONDS = 0.9f
        private const val STAMINA_SYNC_EPSILON = 0.35f
    }

    var position = Vector3f(0f, 0f, 0f)
    var velocity = Vector3f(0f, 0f, 0f)
    var yaw = 0f
    var pitch = 0f
    var onGround: Boolean = false
    var blocking = false
    var isCrouching = false
    /** id лошади, на которой сидит герой; в сети приходит строкой R снимка. */
    var ridingHorseId = 0L
    var gallopingNow = false
        private set
    private var horseSpeed = 0f
    private var horsePhase = 0f
    /** Текущая стойка: в сети приходит из снимка, в одиночной игре меняется локально. */
    var stance = CombatStance.NEUTRAL
        private set
    var wounds = Wounds.NONE
    private var stanceReadyAt = 0f
    private var woundPulseAge = WoundPulse.DURATION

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
    private var levelUpSoundPending = false

    // Атака
    var weapon = Weapon.SWORD
        private set
    var pistolReloading = false
    private var drawLeft = 0f
    private var parryLeft = 0f
    fun parryAnimation() { parryLeft = 0.25f }
    private var previousWeapon = Weapon.SWORD
    private var recoil = 0f
    private var misfireLeft = 0f
    val weaponReady get() = drawLeft == 0f

    fun equip(weapon: Weapon) {
        if (this.weapon == weapon) return
        previousWeapon = this.weapon
        this.weapon = weapon
        drawLeft = Flintlock.DRAW_SECONDS
        combo.reset()
        recoil = 0f
        misfireLeft = 0f
    }

    fun shotAnimation() {
        misfireLeft = 0f
        recoil = 1f
    }

    /** Короткий клевок ствола книзу после осечки — не отдача выстрела. */
    fun misfireAnimation() {
        recoil = 0f
        misfireLeft = MISFIRE_ANIMATION_SECONDS
    }

    /** 0 в покое и на краях, 1 в середине короткой анимации осечки. */
    internal fun misfirePose(): Float {
        if (misfireLeft <= 0f) return 0f
        val progress = (1f - misfireLeft / MISFIRE_ANIMATION_SECONDS).coerceIn(0f, 1f)
        return kotlin.math.sin(progress * kotlin.math.PI.toFloat())
    }

    fun pulseWoundedArm() { if (!isDead) woundPulseAge = 0f }
    fun woundArmFlush() = if (isDead) 0f else WoundPulse.flush(woundPulseAge)
    fun feet() = ShotPoint(position.x, position.y, position.z)

    /** Локальная смена стойки для одиночной игры: те же цена и откат, что на сервере. */
    fun switchStance(next: CombatStance): Boolean {
        if (isDead || next == stance || simTime < stanceReadyAt) return false
        if (!StaminaRules.canPay(stamina, exhausted, StanceRules.SWITCH_COST)) return false
        stamina = (stamina - StanceRules.SWITCH_COST).coerceAtLeast(0f)
        exhausted = StaminaRules.exhaustionState(stamina, exhausted)
        recoveryDelay = maxOf(recoveryDelay, StaminaRules.RECOVERY_DELAY_SECONDS)
        predictSpendUntil = simTime + PREDICTION_GRACE_SECONDS
        stanceReadyAt = simTime + StanceRules.SWITCH_COOLDOWN_SECONDS
        stance = next
        return true
    }

    /** Сброс временной боевой стойки при смерти и возрождении. */
    fun resetStance() {
        stance = CombatStance.NEUTRAL
        stanceReadyAt = 0f
    }

    internal val combo = SwordCombo()
    val attackCooldown get() = combo.cooldown

    private var animTime = 0f
    private var landing = 0f
    var crouchAmount = 0f
        private set
    var stamina = StaminaRules.MAX
        private set
    var exhausted = false
        private set
    private var recoveryDelay = 0f
    private var groundSpeed = 0f
    /** Клиент сообщает серверу лишь фактический бег: этот флаг идёт в следующем POSE. */
    var sprintingNow = false
        private set
    private var dodgeLeft = 0f
    private var dodgeCooldown = 0f
    private var dodgeX = 0f
    private var dodgeZ = 0f
    private var dodgeForward = 0f
    private var dodgeStrafe = 0f
    private var remoteDodgeElapsed = -1f
    private var remoteDodgeForward = 0f
    private var remoteDodgeStrafe = 0f
    private var simTime = 0f
    private var serverManeuverReady = false
    private var lastServerDodgeSerial = 0L
    private var awaitingDodgeAck = false
    private var awaitingDodgeSince = 0f
    private var predictSpendUntil = 0f
    /** Бег уже предсказал ноль сил, но старый снимок сервера ещё может не знать об одышке. */
    private var awaitingExhaustionAck = false
    val dodging get() = dodgeLeft > 0f

    /**
     * Списывает выносливость за взмах клинком. Удар не начинается, пока герой
     * не наберёт нужный запас или пока не отдышится.
     */
    fun spendAttackStamina(oneHandedSkillLevel: Int): Boolean {
        val cost = game.shared.WeaponRules.staminaCost(meleeWeaponWeightG, oneHandedSkillLevel)
        if (isDead || blocking || !StaminaRules.canPay(stamina, exhausted, cost)) return false
        stamina = (stamina - cost).coerceAtLeast(0f)
        exhausted = StaminaRules.exhaustionState(stamina, exhausted)
        recoveryDelay = StaminaRules.RECOVERY_DELAY_SECONDS
        predictSpendUntil = simTime + PREDICTION_GRACE_SECONDS
        return true
    }

    fun dodge(input: PlayerInput, enqueue: (forward: Int, strafe: Int) -> Boolean = { _, _ -> true }): Boolean {
        if (isDead || ridingHorseId != 0L || !onGround || isCrouching || blocking || pistolReloading ||
            !weaponReady || attackCooldown > 0f || dodgeCooldown > 0f || !StaminaRules.canDodge(stamina, exhausted)) return false
        val forward = input.forward.compareTo(input.backward)
        val strafe = input.right.compareTo(input.left)
        if (!enqueue(forward, strafe)) return false
        val side = strafe.toFloat()
        val back = if (forward == 0 && strafe == 0) -1f else forward.toFloat()
        val length = kotlin.math.hypot(back,side).coerceAtLeast(1f)
        dodgeX = (kotlin.math.sin(yaw)*back-kotlin.math.cos(yaw)*side)/length
        dodgeZ = (-kotlin.math.cos(yaw)*back-kotlin.math.sin(yaw)*side)/length
        dodgeForward = back / length
        dodgeStrafe = side / length
        dodgeLeft = StaminaRules.DODGE_SECONDS
        dodgeCooldown = StaminaRules.DODGE_COOLDOWN_SECONDS
        stamina = (stamina - StaminaRules.DODGE_COST).coerceAtLeast(0f)
        exhausted = StaminaRules.exhaustionState(stamina, exhausted)
        recoveryDelay = StaminaRules.RECOVERY_DELAY_SECONDS
        predictSpendUntil = simTime + PREDICTION_GRACE_SECONDS
        combo.cancel()
        return true
    }

    /** Онлайн-уклонение уже предсказано локально; ждём, что сервер увеличит dodgeSerial. */
    fun awaitDodgeAck() {
        awaitingDodgeAck = true
        awaitingDodgeSince = simTime
    }

    private fun resetMovement() {
        dodgeLeft = 0f
        dodgeCooldown = 0f
        dodgeForward = 0f
        dodgeStrafe = 0f
        velocity.zero()
        stamina = StaminaRules.MAX
        exhausted = false
        recoveryDelay = 0f
        awaitingExhaustionAck = false
        groundSpeed = 0f
        horseSpeed = 0f
        gallopingNow = false
        sprintingNow = false
        awaitingDodgeAck = false
        predictSpendUntil = 0f
    }
    private val model = SkeletalModel().apply { meshPreview = java.lang.Boolean.getBoolean("game.hero.preview") }
    var wardrobe by model::wardrobe
    var meleeModelKey: String = game.shared.WeaponRules.DEFAULT_MODEL_KEY
    var meleeWeaponBaseDamage: Int = 25
    var meleeWeaponWeightG: Int = 1200
    var meleeWeaponCanBlock: Boolean = true

    internal fun preview() {
        model.reset()
        model.rightArm.animRot.z = -0.23f
        model.leftArm.animRot.z = 0.23f
        model.draw()
    }
    private var remoteMotion = 0f
    private var remoteSpeed = 0f
    private var remoteSnapshotElapsed = 0f
    private var remoteVertical = 0f
    private var remoteRideVertical = 0f
    private var remote = false
    private var remoteTarget: PlayerSnapshot? = null
    var swordSkill: Int = 0
    private var remoteSwingProgress = 0f
    internal var remoteSwingStage = 1
        private set
    private var remoteSwingLinked = false
    private var remoteSwingLinking = false
    private var remoteSwingSoundPlayed = true
    private var remoteSwingSoundDue = false
    private var jumpQueued = false

    fun eyeHeight() = position.y + ModelRenderer.totalHeight() - 0.2f +
        if (ridingHorseId != 0L) HorseRules.RIDER_LIFT else 0f
    private fun remoteRidingSpeed() = if (remoteMotion > 0f) remoteSpeed else 0f
    internal fun riddenSpeed(): Float = kotlin.math.abs(horseSpeed)
    internal fun horseGaitPhase(): Float = horsePhase
    fun isOnGround() = onGround
    /** Локальное спешивание: сбрасывает только лошадиные скорости, не трогая силы и раны. */
    fun endRideLocal() {
        ridingHorseId = 0L
        gallopingNow = false
        horseSpeed = 0f
        jumpQueued = false
        velocity.x = 0f
        velocity.z = 0f
    }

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
    internal fun attack(
        entities: List<CombatEntity>,
        kind: CombatKind = CombatKind.HIT,
        skillBonus: Int = 0,
        weaponFactor: Float = 1f,
        backstab: (CombatEntity) -> Float? = { null },
    ): List<Pair<CombatEntity, Int>> {
        if (isDead || blocking) return emptyList()
        val hits = mutableListOf<Pair<game.client.CombatEntity, Int>>()

        for (entity in entities) {
            if (entity.isDead) continue
            val dx = entity.position.x - position.x
            val dz = entity.position.z - position.z
            val dist = kotlin.math.sqrt(dx * dx + dz * dz)
            if (dist <= ATTACK_RANGE) {
                // Урон растёт с уровнем и от предметов (меч, кольцо). Скрытая атака
                // добавляет множитель ловкости и «Скрытности» поверх обычного удара.
                val surprise = backstab(entity)
                val hitKind = if (surprise != null) CombatKind.BACKSTAB else kind
                val base = CombatRules.meleeDamage(level, damageBonus, skillBonus, if (surprise != null) CombatKind.HIT else kind, weaponBaseDamage = meleeWeaponBaseDamage)
                val raw = if (surprise != null) (base * surprise).roundToInt().coerceAtLeast(base) else base
                val scaled = if (weaponFactor >= 1f) raw else maxOf(1, (raw * weaponFactor).toInt())
                val damage = StanceRules.outgoingDamage(scaled, stance)
                val dealt = minOf(entity.hp, damage)
                entity.hp -= dealt
                hits.add(entity to dealt)
                if (entity.hp <= 0) {
                    entity.isDead = true
                    entity.deathTime = 0f
                    // Опыт — сразу, а золото с крипа падает монетой (её подбирают на месте)
                    gainXp(CombatRules.CREEP_XP_REWARD)
                }
                if (hitKind == CombatKind.COUNTER) break
            }
        }
        return hits
    }


    /** Начисляет опыт; каждый новый уровень повышает здоровье и полностью лечит. */
    internal fun gainXp(amount: Int) {
        xp = minOf(xp + amount, Leveling.xpForLevel(Leveling.MAX_LEVEL))
        val newLevel = Leveling.levelForXp(xp)
        if (newLevel > level) {
            level = newLevel
            maxHp = Leveling.maxHp(level) + hpBonus
            if (!isDead) hp = maxHp
            levelUpEffectTime = LEVEL_UP_EFFECT_TIME
            levelUpSoundPending = true
        }
    }

    fun initializeLocal(saved: PlayerSnapshot) {
        applyServerState(saved)
        adoptPose(saved)
        // Entering an existing character is not a fresh level-up.
        levelUpSoundPending = false
    }

    fun adopt(saved: PlayerSnapshot) {
        val previous = remoteTarget
        val snap = previous == null || saved.respawnCount != respawnCount || saved.isDead != isDead
        remote = true
        if (!snap && saved.swordSwing != previous?.swordSwing && saved.swordSwing != 0L && !saved.isDead) {
            remoteSwingStage = saved.swordSwingStage
            remoteSwingLinked = saved.swordSwingLinked
            val offset = if (saved.swordSwingStartsAtWindup) 0f else 0.5f
            val progress = offset + saved.swordSwingAge / WorldRules.ATTACK_COOLDOWN
            remoteSwingProgress = if (progress < 1f) progress.coerceAtLeast(0.0001f) else 0f
            remoteSwingSoundPlayed = remoteSwingProgress >= WorldRules.SWORD_WINDUP_FRACTION
            remoteSwingSoundDue = false
        }
        if (snap) {
            remoteSwingProgress = 0f
            remoteSwingSoundPlayed = true
            remoteSwingSoundDue = false
        }
        remoteSwingLinking = saved.swordSwingLinking
        blocking = saved.blocking
        if (snap) remoteDodgeElapsed = -1f
        if (!saved.isDead &&
            ((!snap && saved.dodgeSerial != previous?.dodgeSerial) || (snap && saved.dodgeAge >= 0f))
        ) startRemoteDodge(saved)
        val dx = saved.x - (previous?.x ?: saved.x)
        val dz = saved.z - (previous?.z ?: saved.z)
        val dy = saved.y - (previous?.y ?: saved.y)
        if (!snap && remoteSnapshotElapsed > 0.001f) {
            remoteSpeed = kotlin.math.hypot(dx, dz) / remoteSnapshotElapsed
            remoteRideVertical = dy / remoteSnapshotElapsed
        }
        remoteSnapshotElapsed = 0f
        if (dx * dx + dz * dz > 0.0001f) remoteMotion = 0.18f
        if (kotlin.math.abs(dy) > 0.01f) remoteVertical = kotlin.math.sign(dy) * 0.13f
        applyServerState(saved)
        remoteTarget = saved
        if (snap) {
            adoptPose(saved)
            remoteMotion = 0f
            remoteSpeed = 0f
            remoteVertical = 0f
            remoteRideVertical = 0f
        }
    }

    fun applyServerState(saved: PlayerSnapshot) {
        val horseChanged = ridingHorseId != saved.ridingHorseId
        if (horseChanged) {
            if (!remote) adoptPose(saved)
            horseSpeed = 0f
            gallopingNow = false
            jumpQueued = false
        }
        wardrobe = saved.wardrobe
        meleeModelKey = saved.meleeModelKey
        swordSkill = saved.swordSkill
        stance = saved.stance
        wounds = saved.wounds
        equip(saved.weapon)
        pistolReloading = saved.reloadSeconds > 0f
        if (saved.level > level) {
            levelUpEffectTime = LEVEL_UP_EFFECT_TIME
            if (!remote) levelUpSoundPending = true
        }
        if (saved.respawnCount != respawnCount || (saved.isDead && !isDead)) {
            adoptPose(saved)
            resetMovement()
            onGround = false
            jumpQueued = false
            combo.reset()
            recoil = 0f
            misfireLeft = 0f
            stanceReadyAt = 0f
            woundPulseAge = WoundPulse.DURATION
        }
        ridingHorseId = saved.ridingHorseId
        if (remote) gallopingNow = saved.galloping && ridingHorseId != 0L
        if (ridingHorseId == 0L) gallopingNow = false
        level = saved.level
        maxHp = saved.maxHp
        hp = saved.hp
        gold = saved.gold
        xp = saved.xp
        isDead = saved.isDead
        respawnTimer = saved.respawnTimer
        respawnCount = saved.respawnCount
        // Присед остальных приходит сервером; свой герой держит его сам, чтобы
        // ввод не ждал ответа сети.
        if (remote) isCrouching = saved.crouching
        if (!remote) syncServerManeuver(saved)
    }

    /** True once after a level-up, so the view can play its cue exactly once. */
    fun consumeLevelUpSound(): Boolean {
        val pending = levelUpSoundPending
        levelUpSoundPending = false
        return pending
    }

    /**
     * Сервер — источник истины по выносливости и уклонению. Локальный расход
     * предсказан заранее, поэтому короткое окно не откатываем назад к старому
     * значению снимка; более низкое значение сервера и истёкшее ожидание
     * уклонения применяются сразу.
     */
    private fun syncServerManeuver(saved: PlayerSnapshot) {
        if (!serverManeuverReady) {
            serverManeuverReady = true
            lastServerDodgeSerial = saved.dodgeSerial
            stamina = saved.stamina
            exhausted = saved.exhausted
            awaitingExhaustionAck = false
            // Переподключились посреди уклонения — доигрываем остаток, как его видит сервер.
            if (saved.dodgeAge >= 0f && !saved.isDead) {
                dodgeLeft = (StaminaRules.DODGE_SECONDS - saved.dodgeAge).coerceAtLeast(0f)
                dodgeX = saved.dodgeDirX
                dodgeZ = saved.dodgeDirZ
                dodgeForward = saved.dodgeDirX * sin(saved.yaw) - saved.dodgeDirZ * kotlin.math.cos(saved.yaw)
                dodgeStrafe = -(saved.dodgeDirX * kotlin.math.cos(saved.yaw) + saved.dodgeDirZ * sin(saved.yaw))
                dodgeCooldown = (StaminaRules.DODGE_COOLDOWN_SECONDS - saved.dodgeAge).coerceAtLeast(0f)
            }
            return
        }
        if (saved.dodgeSerial > lastServerDodgeSerial) {
            lastServerDodgeSerial = saved.dodgeSerial
            awaitingDodgeAck = false
        }
        var force = false
        if (awaitingDodgeAck && simTime - awaitingDodgeSince > DODGE_ACK_TIMEOUT_SECONDS) {
            // Сервер не принял манёвр: откатываем предсказанный рывок и берём его запас сил.
            awaitingDodgeAck = false
            dodgeLeft = 0f
            force = true
        }
        val predicting = simTime < predictSpendUntil
        when {
            force || saved.stamina < stamina - 0.001f -> {
                stamina = saved.stamina
                adoptServerExhaustion(saved)
            }
            predicting -> if (saved.exhausted) {
                exhausted = true
                awaitingExhaustionAck = false
            }
            kotlin.math.abs(saved.stamina - stamina) >= STAMINA_SYNC_EPSILON || saved.exhausted != exhausted -> {
                stamina = saved.stamina
                adoptServerExhaustion(saved)
            }
        }
    }

    /**
     * Одышка, предсказанная бегом, не снимается старым снимком с остатком 1–2 силы:
     * сервер мог не успеть списать последний рывок перед остановкой. Ждём его
     * подтверждения или восстановления до 30.
     */
    private fun adoptServerExhaustion(saved: PlayerSnapshot) {
        if (saved.exhausted) {
            awaitingExhaustionAck = false
            exhausted = true
            return
        }
        if (awaitingExhaustionAck && saved.stamina < StaminaRules.EXHAUSTION_CLEAR) {
            exhausted = true
            return
        }
        awaitingExhaustionAck = false
        exhausted = false
    }

    private fun startRemoteDodge(saved: PlayerSnapshot) {
        remoteDodgeForward = saved.dodgeDirX * sin(saved.yaw) - saved.dodgeDirZ * kotlin.math.cos(saved.yaw)
        remoteDodgeStrafe = -(saved.dodgeDirX * kotlin.math.cos(saved.yaw) + saved.dodgeDirZ * sin(saved.yaw))
        if (remoteDodgeForward == 0f && remoteDodgeStrafe == 0f) remoteDodgeForward = -1f
        remoteDodgeElapsed = saved.dodgeAge
            .takeIf { it >= 0f }
            ?.coerceIn(0f, StaminaRules.DODGE_SECONDS - 0.01f)
            ?: 0f
    }

    internal data class DodgePose(val progress: Float, val forward: Float, val strafe: Float)

    /** Прогресс читаемой позы уклонения: у своего героя — предсказанный, у чужого — из снимка. */
    internal fun dodgePose(): DodgePose? {
        if (remote) {
            if (remoteDodgeElapsed < 0f) return null
            return DodgePose(
                (remoteDodgeElapsed / StaminaRules.DODGE_SECONDS).coerceIn(0f, 1f),
                remoteDodgeForward, remoteDodgeStrafe,
            )
        }
        if (!dodging) return null
        return DodgePose(
            (1f - dodgeLeft / StaminaRules.DODGE_SECONDS).coerceIn(0f, 1f),
            dodgeForward, dodgeStrafe,
        )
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
    fun takeDamage(raw: Int, extraDefense: Int = 0, absorb: (Int) -> Int = { 0 }): Int {
        val reduced = StanceRules.incomingDamage(
            CombatRules.mitigatedDamage(raw, defense + extraDefense, wardrobe.protection), stance,
        )
        val dealt = minOf(hp, reduced - absorb(reduced))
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
                if (cityWorld) {
                    val spawn = game.shared.CitySites.spawn()
                    position.set(spawn.x,ground(spawn.x,spawn.z),spawn.z)
                } else position.set(0f, 10f, 0f)
                resetMovement()
                respawnTimer = 0f
            }
        } else {
            updateAnimations(dt)
        }
    }

    fun updateAnimations(dt: Float) {
        if (remote) remoteSnapshotElapsed += dt
        drawLeft = (drawLeft - dt).coerceAtLeast(0f)
        parryLeft = (parryLeft - dt).coerceAtLeast(0f)
        recoil = (recoil - 6f * dt).coerceAtLeast(0f)
        misfireLeft = (misfireLeft - dt).coerceAtLeast(0f)
        woundPulseAge = (woundPulseAge + dt).coerceAtMost(WoundPulse.DURATION)
        if (remote) {
            if (remoteSwingProgress > 0f) {
                val previous = remoteSwingProgress
                val next = previous + dt / WorldRules.ATTACK_COOLDOWN
                if (!remoteSwingSoundPlayed && previous < WorldRules.SWORD_WINDUP_FRACTION &&
                    next >= WorldRules.SWORD_WINDUP_FRACTION) remoteSwingSoundDue = true
                if (next >= WorldRules.SWORD_WINDUP_FRACTION) remoteSwingSoundPlayed = true
                remoteSwingProgress = if (next >= 1f) 0f else next
            }
            remoteTarget?.let { target ->
                val weight = 1f - kotlin.math.exp(-18f * dt)
                position.lerp(Vector3f(target.x,target.y,target.z),weight)
                val delta = target.yaw - yaw
                yaw += kotlin.math.atan2(kotlin.math.sin(delta),kotlin.math.cos(delta))*weight
            }
            remoteMotion = (remoteMotion - dt).coerceAtLeast(0f)
            remoteVertical = (remoteVertical - dt * kotlin.math.sign(remoteVertical)).let {
                if (it * remoteVertical > 0f) it else 0f
            }
            if (remoteDodgeElapsed >= 0f) {
                remoteDodgeElapsed += dt
                if (remoteDodgeElapsed >= StaminaRules.DODGE_SECONDS) remoteDodgeElapsed = -1f
            }
            animTime += dt * if (remoteMotion > 0f) 1.6f else 1f
        }
        if (ridingHorseId != 0L) {
            val speed = if (remote) remoteRidingSpeed() else kotlin.math.abs(horseSpeed)
            val direction = if (!remote && horseSpeed < 0f) -1f else 1f
            horsePhase += direction * dt * HorseModel.phaseRate(speed, gallopingNow)
        }
        levelUpEffectTime = (levelUpEffectTime - dt).coerceAtLeast(0f)
    }

    fun getAttackAnimProgress() = if (remote) remoteSwingProgress else combo.progress

    /** Сигнал звука взмаха для удалённого героя: один раз в начале движения клинка. */
    fun consumeSwingSound(): Boolean {
        val due = remoteSwingSoundDue
        remoteSwingSoundDue = false
        return due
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

    fun update(dt: Float, input: PlayerInput, interactables: List<InteractableObject>, churchOpen: Boolean = true) {
        simTime += dt
        val wasAirborne = !onGround && velocity.y < -2f
        val allSolids = if (cityWorld) emptyList() else interactables.map { it.collisionBox } + sceneryBoxes +
            if (churchOpen) emptyList() else listOf(ChurchDoors.closedBox)
        val modelBB = ModelRenderer.getBoundingBox()
        if (ridingHorseId != 0L) {
            updateRiding(dt, input, allSolids, modelBB, wasAirborne)
            return
        }

        dodgeCooldown = (dodgeCooldown-dt).coerceAtLeast(0f)
        dodgeLeft = (dodgeLeft-dt).coerceAtLeast(0f)
        if (!onGround) dodgeLeft = 0f
        val forward = input.forward.compareTo(input.backward).toFloat()
        val sideways = input.right.compareTo(input.left).toFloat()
        val sprint = input.sprint && forward > 0f && !isCrouching && !blocking && !exhausted
        val woundScale = WoundRules.speedFactor(wounds)
        val speed = when {
            isCrouching -> MOVE_SPEED * 0.4f
            sprint -> MOVE_SPEED * SPRINT_MULTIPLIER
            forward < 0f || blocking -> MOVE_SPEED * 0.75f
            else -> MOVE_SPEED
        } * woundScale
        val scale = speed / kotlin.math.hypot(forward,sideways).coerceAtLeast(1f)
        val sinYaw = kotlin.math.sin(yaw)
        val cosYaw = kotlin.math.cos(yaw)
        val dodgeSpeed = MOVE_SPEED * SPRINT_MULTIPLIER * woundScale
        val dx = (if (dodging) dodgeX*dodgeSpeed else (sinYaw * forward - cosYaw * sideways) * scale) - velocity.x
        val dz = (if (dodging) dodgeZ*dodgeSpeed else (-cosYaw * forward - sinYaw * sideways) * scale) - velocity.z
        val acceleration = when {
            dodging -> 50f
            !onGround -> 3f
            speed < groundSpeed || forward == 0f && sideways == 0f -> 21f
            else -> 12f
        }
        val change = (acceleration * dt / kotlin.math.hypot(dx,dz).coerceAtLeast(0.0001f)).coerceAtMost(1f)
        velocity.x += dx * change
        velocity.z += dz * change
        val startX = position.x
        val startZ = position.z
        val moveX = velocity.x * dt
        val moveZ = velocity.z * dt

        // На 10 FPS рывок переносит за кадр 0.54 м, а перегородка в городе тоньше 0.2 м.
        // Дробим перенос на короткие проверки со скольжением по осям: тонкая стена
        // больше не проскакивается целиком, а вдоль неё по-прежнему можно скользить.
        val steps = kotlin.math.ceil(kotlin.math.hypot(moveX, moveZ) / MAX_COLLISION_STEP).toInt().coerceIn(1, 32)
        var stepX = moveX / steps
        var stepZ = moveZ / steps
        repeat(steps) {
            if (stepX != 0f) {
                val testX = (position.x + stepX).coerceIn(-limit, limit)
                val stepYForX = maxOf(position.y, ground(testX, position.z) - modelBB.minY)
                var canMoveX = !cityWorld || game.shared.CityDecor.canStand(testX,position.z,.3f)
                for (solid in allSolids) {
                    if (bbCollides3D(testX, stepYForX, position.z, modelBB, solid)) {
                        canMoveX = false
                        break
                    }
                }
                if (canMoveX) position.x = testX else { stepX = 0f; velocity.x = 0f }
            }
            if (stepZ != 0f) {
                val testZ = (position.z + stepZ).coerceIn(-limit, limit)
                val stepYForZ = maxOf(position.y, ground(position.x, testZ) - modelBB.minY)
                var canMoveZ = !cityWorld || game.shared.CityDecor.canStand(position.x,testZ,.3f)
                for (solid in allSolids) {
                    if (bbCollides3D(position.x, stepYForZ, testZ, modelBB, solid)) {
                        canMoveZ = false
                        break
                    }
                }
                if (canMoveZ) position.z = testZ else { stepZ = 0f; velocity.z = 0f }
            }
        }
        if (position.x == startX) velocity.x = 0f
        if (position.z == startZ) velocity.z = 0f
        groundSpeed = kotlin.math.hypot(position.x-startX,position.z-startZ) / dt.coerceAtLeast(0.00001f)
        sprintingNow = !dodging && sprint && groundSpeed >
            (MOVE_SPEED + StaminaRules.SPRINT_SPEED_THRESHOLD) * woundScale
        if (sprintingNow) {
            val wasExhausted = exhausted
            stamina = (stamina - StaminaRules.SPRINT_DRAIN_PER_SECOND*dt).coerceAtLeast(0f)
            exhausted = StaminaRules.exhaustionState(stamina, exhausted)
            if (!wasExhausted && exhausted) awaitingExhaustionAck = true
            recoveryDelay = StaminaRules.RECOVERY_DELAY_SECONDS
            // An in-flight pose can still contain the pre-sprint stamina. Keep the
            // predicted spend until the server has had time to process recent poses.
            predictSpendUntil = simTime + PREDICTION_GRACE_SECONDS
        } else {
            recoveryDelay = (recoveryDelay-dt).coerceAtLeast(0f)
            if (recoveryDelay == 0f && onGround) {
                val recovery = StaminaRules.recoveryPerSecond(groundSpeed < 0.1f)
                stamina = (stamina + recovery*dt).coerceAtMost(StaminaRules.MAX)
                exhausted = StaminaRules.exhaustionState(stamina, exhausted)
                if (!exhausted) awaitingExhaustionAck = false
            }
        }

        // Прыжок по удержанию (input.jump) или по запомненному короткому нажатию
        val wantsJump = input.jump || jumpQueued
        jumpQueued = false
        updateVertical(dt, wantsJump, allSolids, modelBB, JUMP_FORCE, allowJump = !dodging, startX, startZ)

        animTime += dt * when {
            groundSpeed < 0.05f -> 1f
            isCrouching -> 5f
            else -> 4.5f + groundSpeed * 1.6f
        }
        val target = if (isCrouching && onGround) 1f else 0f
        crouchAmount += (target - crouchAmount).coerceIn(-6f*dt, 6f*dt)
        landing = if (wasAirborne && onGround) 1f else (landing - dt*6f).coerceAtLeast(0f)
    }

    /**
     * Верховая езда. Аллюр задаёт W/S, поворот — A/D (мышь тоже вращает
     * камеру и всадника). Shift поднимает лошадь в галоп; Space — прыжок.
     * Столкновения и опора те же, что у пешего героя, поэтому заборы, стены
     * и крыши работают без исключений.
     */
    private fun updateRiding(
        dt: Float, input: PlayerInput, allSolids: List<CollisionBox>,
        modelBB: CollisionBox, wasAirborne: Boolean,
    ) {
        dodgeLeft = 0f
        dodgeCooldown = 0f
        blocking = false
        sprintingNow = false
        isCrouching = false
        val turn = (if (input.left) 1f else 0f) - (if (input.right) 1f else 0f)
        yaw += turn * HorseRules.TURN_SPEED * dt * (if (onGround) 1f else 0.55f)
        val forward = input.forward.compareTo(input.backward).toFloat()
        val wantsGallop = input.sprint && forward > 0f
        val target = when {
            forward > 0f -> if (wantsGallop) HorseRules.GALLOP_SPEED else HorseRules.TROT_SPEED
            forward < 0f -> -HorseRules.REVERSE_SPEED
            else -> 0f
        }
        val acceleration = when {
            forward > 0f -> if (wantsGallop) HorseRules.GALLOP_ACCELERATION else HorseRules.TROT_ACCELERATION
            else -> HorseRules.DECELERATION
        }
        val change = acceleration * dt
        horseSpeed = if (horseSpeed < target) minOf(target, horseSpeed + change)
        else maxOf(target, horseSpeed - change)
        velocity.x = kotlin.math.sin(yaw) * horseSpeed
        velocity.z = -kotlin.math.cos(yaw) * horseSpeed

        val startX = position.x
        val startZ = position.z
        val moveX = velocity.x * dt
        val moveZ = velocity.z * dt
        val steps = kotlin.math.ceil(kotlin.math.hypot(moveX, moveZ) / MAX_COLLISION_STEP)
            .toInt().coerceIn(1, 64)
        var stepX = moveX / steps
        var stepZ = moveZ / steps
        repeat(steps) {
            if (stepX != 0f) {
                val testX = (position.x + stepX).coerceIn(-limit, limit)
                val stepY = maxOf(position.y, ground(testX, position.z) - modelBB.minY)
                var canMove = !cityWorld || game.shared.CityDecor.canStand(testX, position.z, .6f)
                for (solid in allSolids) {
                    if (bbCollides3D(testX, stepY, position.z, modelBB, solid)) {
                        canMove = false
                        break
                    }
                }
                if (canMove) position.x = testX else { stepX = 0f; velocity.x = 0f }
            }
            if (stepZ != 0f) {
                val testZ = (position.z + stepZ).coerceIn(-limit, limit)
                val stepY = maxOf(position.y, ground(position.x, testZ) - modelBB.minY)
                var canMove = !cityWorld || game.shared.CityDecor.canStand(position.x, testZ, .6f)
                for (solid in allSolids) {
                    if (bbCollides3D(position.x, stepY, testZ, modelBB, solid)) {
                        canMove = false
                        break
                    }
                }
                if (canMove) position.z = testZ else { stepZ = 0f; velocity.z = 0f }
            }
        }
        if (position.x == startX) velocity.x = 0f
        if (position.z == startZ) velocity.z = 0f
        groundSpeed = kotlin.math.hypot(position.x - startX, position.z - startZ) / dt.coerceAtLeast(0.00001f)
        if (groundSpeed + 0.08f < kotlin.math.abs(horseSpeed)) horseSpeed *= 0.22f
        if (kotlin.math.abs(horseSpeed) < 0.02f) horseSpeed = 0f
        gallopingNow = wantsGallop && horseSpeed > HorseRules.GALLOP_MIN_SPEED

        // Лошадь не тратит силы всадника на галоп; пока герой в седле, силы восстанавливаются.
        recoveryDelay = (recoveryDelay - dt).coerceAtLeast(0f)
        if (recoveryDelay == 0f && onGround) {
            val recovery = StaminaRules.recoveryPerSecond(groundSpeed < 0.1f)
            stamina = (stamina + recovery * dt).coerceAtMost(StaminaRules.MAX)
            exhausted = StaminaRules.exhaustionState(stamina, exhausted)
            if (!exhausted) awaitingExhaustionAck = false
        }

        val wantsJump = input.jump || jumpQueued
        jumpQueued = false
        updateVertical(dt, wantsJump, allSolids, modelBB, HorseRules.JUMP_FORCE, allowJump = true, startX, startZ)
        animTime += dt * if (kotlin.math.abs(horseSpeed) < 0.05f) 1f else 3f
        crouchAmount += (0f - crouchAmount).coerceIn(-6f * dt, 6f * dt)
        landing = if (wasAirborne && onGround) 1f else (landing - dt * 6f).coerceAtLeast(0f)
    }

    /** Вертикальная часть движения: общая для пешего героя и всадника. */
    private fun updateVertical(
        dt: Float, wantsJump: Boolean, allSolids: List<CollisionBox>, modelBB: CollisionBox,
        jumpForce: Float, allowJump: Boolean, startX: Float, startZ: Float,
    ) {
        val modelBBMinY = modelBB.minY
        val modelBBMaxY = modelBB.maxY
        val prevPosY = position.y
        val prevMinY = position.y + modelBBMinY
        val prevMaxY = position.y + modelBBMaxY
        val startedOnTerrain = onGround && velocity.y <= 0f &&
            kotlin.math.abs(prevMinY - ground(startX, startZ)) < 0.001f

        velocity.y += GRAVITY * dt
        if (wantsJump && onGround && allowJump) {
            velocity.y = jumpForce
            onGround = false
        }
        position.y += velocity.y * dt

        val newMinY = position.y + modelBBMinY
        val newMaxY = position.y + modelBBMaxY
        onGround = false
        if (velocity.y <= 0f) {
            val ground = ground(position.x, position.z)
            var landY: Float? = ground.takeIf { newMinY <= it }
            // Follow a continuous downhill terrain surface. Stepping off an object or
            // the pier still falls normally, as does an intentional jump.
            val horizontalDistance = kotlin.math.hypot(position.x - startX, position.z - startZ)
            val drop = prevMinY - ground
            val snapDistance = (horizontalDistance * MAX_GROUND_SLOPE).coerceAtMost(MAX_GROUND_SNAP)
            if (landY == null && startedOnTerrain && velocity.y <= 0f &&
                (cityWorld || Terrain.onPier(startX, startZ) == Terrain.onPier(position.x, position.z)) &&
                drop >= 0f && drop <= snapDistance &&
                allSolids.none { bbCollides3D(position.x, ground - modelBBMinY, position.z, modelBB, it) }) {
                landY = ground
            }
            for (solid in allSolids) {
                if (!bbXZOverlaps(position.x, position.z, solid, modelBB)) continue
                val topY = solid.maxY
                if (newMinY <= topY && prevMinY >= topY - 0.02f) {
                    if (landY == null || topY > landY) landY = topY
                }
            }
            if (landY != null) {
                position.y = landY - modelBBMinY
                velocity.y = 0f
                onGround = true
            }
        } else {
            var underside: Float? = null
            for (solid in allSolids) {
                if (!bbXZOverlaps(position.x, position.z, solid, modelBB)) continue
                val bottom = solid.minY
                if (prevMaxY <= bottom + 0.02f && newMaxY >= bottom) {
                    if (underside == null || bottom < underside) underside = bottom
                }
            }
            if (underside != null) {
                position.y = underside - modelBBMaxY
                velocity.y = 0f
            } else {
                var hitCeiling = false
                var ceilingY: Float? = null
                for (solid in allSolids) {
                    if (!bbCollides3D(position.x, position.y, position.z, modelBB, solid)) continue
                    val playerCenterY = position.y + modelBB.centerY()
                    if (solid.centerY() > playerCenterY) {
                        hitCeiling = true
                        if (ceilingY == null || solid.maxY > ceilingY) ceilingY = solid.maxY
                    }
                }
                if (hitCeiling && ceilingY != null) {
                    val climbHeight = ceilingY
                    val requiredY = climbHeight - modelBBMinY
                    if (climbHeight - prevMinY <= 2.0f) {
                        var canClimb = true
                        for (solid in allSolids) {
                            if (solid.maxY == ceilingY) continue
                            if (bbCollides3D(position.x, requiredY, position.z, modelBB, solid)) {
                                canClimb = false
                                break
                            }
                        }
                        if (canClimb) {
                            position.y = requiredY
                            velocity.y = 0f
                            onGround = true
                        } else {
                            position.y = prevPosY
                            velocity.y = 0f
                        }
                    } else {
                        position.y = prevPosY
                        velocity.y = 0f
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

    fun drawBody() {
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

        val riding = ridingHorseId != 0L
        // Тень под ногами — визуально «ставит» персонажа на землю.
        if (onGround && !isDead) {
            if (riding) drawShadow(0.47f, 0.92f) else drawShadow()
        }

        if (riding) {
            val coat = HorseRules.spawn(ridingHorseId)?.coat ?: 0x342B27
            val travel = if (remote) remoteRidingSpeed() else riddenSpeed()
            val speed = (travel / HorseRules.GALLOP_SPEED).coerceIn(0f, 1f)
            val airborne = if (remote) position.y > ground(position.x, position.z) + .08f else !onGround
            val vertical = if (remote) remoteRideVertical else velocity.y
            val progress = (.5f - .5f * vertical / HorseRules.JUMP_FORCE).coerceIn(0f, 1f)
            val seat = HorseModel.draw(coat, horsePhase, speed, gallopingNow, airborne, ridingHorseId, progress, mounted = true)
            HorseModel.placeRider(seat)
            model.rightArmFlush = woundArmFlush()
            if (isDead) {
                glTranslatef(0f, 0.12f, 0f)
                glRotatef(90f, 0f, 0f, 1f)
                SkeletalAnimator.draw(model)
            } else {
                SkeletalAnimator.ride(model, horsePhase, gallopingNow, speed, airborne)
                SkeletalAnimator.draw(model)
            }
        } else {
            val attackProgress = getAttackAnimProgress()
            animateSkeleton(attackProgress)
            model.meleeModelKey = meleeModelKey
            model.rightArmFlush = woundArmFlush()
            if (isDead) {
                glTranslatef(0f, 0.12f, 0f)
                glRotatef(90f, 0f, 0f, 1f)
                SkeletalAnimator.draw(model)
            } else {
                val visibleWeapon = if (weapon == Weapon.HOLSTERED && drawLeft > 0f) previousWeapon else weapon
                model.draw(drawRightHand = when (visibleWeapon) {
                    Weapon.PISTOL -> PistolModel::draw
                    Weapon.SWORD -> ({ MeleeWeaponRenderer.draw(meleeModelKey) })
                    Weapon.HOLSTERED -> null
                }, swordGrip = visibleWeapon == Weapon.SWORD, pistolGrip = visibleWeapon == Weapon.PISTOL)
            }
        }

        // Кольцо повышения уровня расходится под ногами
        if (!isDead) drawLevelUpRing()

        glPopMatrix()

    }


    /** Мягкое тёмное пятно чуть выше поверхности под ногами персонажа. */
    private fun drawShadow(rx: Float = 0.38f, rz: Float = 0.30f) {
        // Тень не должна писать в глубину: настил причала рисуется в terrain.draw
        // до персонажей, иначе квадрат тени перекрывает доски и в них остаётся
        // «дыра» с фоном. Заодно изолируем состояние от текстур и тумана сцены.
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_CURRENT_BIT or GL_DEPTH_BUFFER_BIT)
        try {
            glDisable(GL_TEXTURE_2D)
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_FOG)
            glDisable(GL_LIGHTING)
            glDisable(GL_CULL_FACE)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)

            val strength = 0.38f
            val radii = floatArrayOf(0f, 0.35f, 0.62f, 0.82f, 1f)
            val steps = 24
            fun alpha(r: Float): Float {
                val falloff = 1f - r * r
                return strength * falloff * falloff
            }
            for (ring in 0 until radii.lastIndex) {
                val inner = radii[ring]
                val outer = radii[ring + 1]
                glBegin(GL_TRIANGLE_STRIP)
                for (i in 0..steps) {
                    val angle = i.toFloat() * 2f * kotlin.math.PI.toFloat() / steps
                    val dx = kotlin.math.cos(angle)
                    val dz = kotlin.math.sin(angle)
                    glColor4f(0f, 0f, 0f, alpha(inner))
                    glVertex3f(dx * rx * inner, 0.02f, dz * rz * inner)
                    glColor4f(0f, 0f, 0f, alpha(outer))
                    glVertex3f(dx * rx * outer, 0.02f, dz * rz * outer)
                }
                glEnd()
            }
        } finally {
            glPopAttrib()
        }
    }

    /** Полоски HP и опыта, число уровня над головой; повёрнуты к камере, чтобы читаться с любого ракурса. */
    fun drawOverHeadBars(cameraPos: Vector3f) {
        if (isDead) return
        val barWidth = 1.2f
        val hpHeight = 0.12f
        val xpHeight = 0.07f
        val hpY = ModelRenderer.totalHeight() + 0.3f +
            if (ridingHorseId != 0L) HorseRules.RIDER_LIFT else 0f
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

    internal fun locomotionState(): SkeletalAnimator.State {
        val moving = if (remote) remoteMotion > 0f else groundSpeed > 0.05f
        val rising = if (remote) remoteVertical > 0f else !onGround && velocity.y >= 0f
        val falling = if (remote) remoteVertical < 0f else !onGround && velocity.y < 0f
        return when {
            rising -> SkeletalAnimator.State.JUMP
            falling -> SkeletalAnimator.State.FALL
            isCrouching && moving -> SkeletalAnimator.State.CROUCH_WALK
            isCrouching -> SkeletalAnimator.State.CROUCH
            moving && (if (remote) remoteSpeed else groundSpeed) >
                (MOVE_SPEED + 0.3f) * WoundRules.speedFactor(wounds) -> SkeletalAnimator.State.SPRINT
            moving -> SkeletalAnimator.State.WALK
            else -> SkeletalAnimator.State.IDLE
        }
    }

    private fun animateSkeleton(attackProgress: Float) {
        val state = locomotionState()
        val rising = state == SkeletalAnimator.State.JUMP
        val rise = if (remote) { if (rising) 1f else 0f } else (0.5f + velocity.y / 9f).coerceIn(0f,1f)
        SkeletalAnimator.animate(model, state, if (remote) animTime * 4f else animTime, crouchAmount, landing, rise,
            legWounded = !isDead && wounds.hasLeg)
        val gait = model.nativeLocomotionClip
        val idleMelee = attackProgress <= 0.0001f && !blocking && parryLeft <= 0f &&
            combo.cooldown <= 0f && !isDead && dodgePose() == null
        if (weapon == Weapon.SWORD) {
            if (parryLeft > 0f && !isDead) {
                SkeletalAnimator.block(model)
                val sweep = kotlin.math.sin(parryLeft * 4f * kotlin.math.PI.toFloat())
                model.rightArm.animRot.y += sweep * 0.65f
                model.blade.animRot.z -= sweep * 0.85f
            } else if (blocking && !isDead) SkeletalAnimator.block(model)
            else if (!idleMelee) SkeletalAnimator.swordAttack(model, attackProgress, swordSkill,
                if (remote) remoteSwingStage else combo.stage,
                if (remote) remoteSwingLinked else combo.linkedFromPrevious,
                if (remote) remoteSwingLinking else combo.linking)
        }
        val animWeapon = if (weapon == Weapon.HOLSTERED && drawLeft > 0f) previousWeapon else weapon
        if (animWeapon != Weapon.HOLSTERED && (animWeapon == Weapon.PISTOL || drawLeft > 0f)) {
            val progress = if (weapon == Weapon.HOLSTERED) drawLeft / Flintlock.DRAW_SECONDS else 1f - drawLeft / Flintlock.DRAW_SECONDS
            SkeletalAnimator.readyWeapon(model, animWeapon, progress, pistolReloading, recoil, misfirePose())
        }
        if (!isDead && weapon != Weapon.HOLSTERED) {
            val freeArms = weaponReady && attackProgress <= 0.0001f && !blocking && parryLeft <= 0f &&
                !pistolReloading && !dodging && misfirePose() <= 0f
            SkeletalAnimator.stance(model, stance, freeArms)
        }
        // Уклонение читается и у своего героя, и у удалённого игрока: наклон,
        // присед и выставленная для равновесия рука не зависят от вида оружия.
        if (!isDead) dodgePose()?.let { dodge ->
            SkeletalAnimator.dodge(model, dodge.progress, dodge.forward, dodge.strafe)
        }
        if (weapon == Weapon.SWORD && weaponReady && !isDead && !blocking && parryLeft <= 0f &&
            dodgePose() == null && gait != null && (attackProgress > 0f || combo.cooldown > 0f)) {
            SkeletalModel.attackClip(meleeModelKey, if (remote) remoteSwingStage else combo.stage)?.let {
                model.nativeLocomotionClip = if (gait == "Idle") SkeletalModel.carryClip(meleeModelKey) else gait
                model.attackOverlay = it
                model.attackPhase = attackProgress.coerceIn(0f, 1f)
            }
        } else if (idleMelee && weapon == Weapon.SWORD && stance == game.shared.CombatStance.NEUTRAL) {
            if (state == SkeletalAnimator.State.IDLE) model.nativeLocomotionClip = SkeletalModel.carryClip(meleeModelKey)
            else if (model.nativeLocomotionClip == null && !dodging && !wounds.hasLeg) {
                model.nativeLocomotionClip = when (state) {
                    SkeletalAnimator.State.WALK -> "Walk"
                    SkeletalAnimator.State.SPRINT -> "Sprint"
                    SkeletalAnimator.State.JUMP, SkeletalAnimator.State.FALL -> "Jump"
                    else -> null
                }
            }
        }
    }

    internal fun currentLocomotionClip(): String? {
        animateSkeleton(0f)
        return model.nativeLocomotionClip
    }
}
