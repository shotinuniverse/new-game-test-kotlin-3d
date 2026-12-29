package game.shared

/**
 * Боевой баланс, общий для сервера и одиночной игры.
 * Менять урон, дальность и награды нужно здесь, а не в двух копиях правил.
 */
object CombatRules {
    const val PLAYER_ATTACK_RANGE = 2.0f
    const val CREEP_SPEED = 2.5f
    const val CREEP_ATTACK_DAMAGE = 10
    const val CREEP_ATTACK_RANGE = 1.5f
    const val CREEP_ATTACK_COOLDOWN = 1.0f
    const val CREEP_GOLD_REWARD = 15
    const val CREEP_XP_REWARD = 25
    const val CHEST_GOLD_REWARD = 50
    const val COUNTER_SECONDS = 1.2f
    const val WINDUP_NANOS = 600_000_000L
    const val WINDUP_SECONDS = WINDUP_NANOS / 1_000_000_000f
    const val BANDIT_REACH = 1.55f
    const val NETWORK_ALLOWANCE = 100_000_000L
    const val STAGGER_SECONDS = 0.4f

    const val GUARDIAN_DAMAGE = 18
    const val GUARDIAN_STRIKE_RANGE = 1.7f
    const val GUARDIAN_WINDUP_SECONDS = 0.75f
    const val BANDIT_DETECTION_BONUS = 1f
    const val BANDIT_SHOT_SPREAD = 0.14f
    const val MELEE_STAMINA_BASE = 20f
    const val MELEE_STAMINA_MAX_REDUCTION = 0.5f
    const val MELEE_STAMINA_RECOVERY_DELAY = StaminaRules.RECOVERY_DELAY_SECONDS

    /** Линейное снижение до 99-го уровня и награда за полное мастерство. */
    fun meleeStaminaCost(oneHandedSkillLevel: Int): Float {
        val level = oneHandedSkillLevel.coerceIn(0, SkillStage.MASTERY.cap)
        if (level == SkillStage.MASTERY.cap) return 8f
        return MELEE_STAMINA_BASE * (1f - MELEE_STAMINA_MAX_REDUCTION * level / SkillStage.MASTERY.cap)
    }

    fun canBlock(progress: CharacterProgress) = progress.skillStage(Skill.ONE_HANDED) >= SkillStage.TRAINED
    fun canParry(progress: CharacterProgress) = progress.skillStage(Skill.ONE_HANDED) >= SkillStage.ADEPT
    fun canCounter(progress: CharacterProgress) = progress.skillStage(Skill.ONE_HANDED) >= SkillStage.MASTERY

    fun swordHit(progress: CharacterProgress, counter: Boolean, roll: () -> Int = { kotlin.random.Random.nextInt(4) }) =
        when {
            progress.skillLevel(Skill.ONE_HANDED) == 100 && roll() == 0 -> CombatKind.CRITICAL
            counter && canCounter(progress) -> CombatKind.COUNTER
            else -> CombatKind.HIT
        }

    fun meleeDamage(level: Int, itemBonus: Int, skillBonus: Int, kind: CombatKind, weaponBaseDamage: Int = 25): Int {
        val base = Leveling.attackDamage(level, weaponBaseDamage) + itemBonus + skillBonus
        return when (kind) {
            CombatKind.CRITICAL -> base + base / 2
            CombatKind.COUNTER -> base + base / 3
            else -> base
        }
    }

    /** Защита гасит удар, но попадание всегда снимает хотя бы 1 здоровье. */
    fun mitigatedDamage(raw: Int, defense: Int, protection: Int): Int =
        maxOf(1, raw - defense - protection)

    fun creepHitDamage(heavy: Boolean): Int = if (heavy) GUARDIAN_DAMAGE else CREEP_ATTACK_DAMAGE
}

/** Only a new press arms the blade. Holding or rapidly tapping cannot renew the window. */
class SwordGuard(private val allowance: Long = 0L) {
    private var held = false
    private var armedAt: Long? = null
    private var readyAt = Long.MIN_VALUE

    fun update(blocking: Boolean, now: Long) {
        if (!blocking) armedAt = null
        else if (!held && now >= readyAt) {
            armedAt = now
            readyAt = now + 500_000_000L
        }
        held = blocking
    }

    /** Full absorption marks a parry even when armour reduced the hit to one point. */
    fun absorb(
        damage: Int, yaw: Float, dx: Float, dz: Float, now: Long, windupAt: Long, progress: CharacterProgress,
        stance: CombatStance = CombatStance.NEUTRAL,
        weaponCanBlock: Boolean = true,
    ): Int {
        if (!weaponCanBlock || !held || !CombatRules.canBlock(progress) || !WorldRules.facingAttack(yaw, dx, dz)) return 0
        return if (CombatRules.canParry(progress) && parry(now, windupAt)) damage
        else WorldRules.blockedDamage(damage, stance)
    }

    private fun parry(now: Long, windupAt: Long): Boolean {
        val start = armedAt ?: return false
        armedAt = null
        return start >= windupAt && now - start in 0L..(CombatRules.WINDUP_NANOS + allowance)
    }
}
