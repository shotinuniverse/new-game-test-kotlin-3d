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
    const val GUARDIAN_DAMAGE = 18
    const val GUARDIAN_STRIKE_RANGE = 1.7f
    const val GUARDIAN_WINDUP_SECONDS = 0.75f
    const val BANDIT_DETECTION_BONUS = 1f
    const val BANDIT_SHOT_SPREAD = 0.14f

    fun meleeDamage(level: Int, itemBonus: Int, skillBonus: Int, critical: Boolean): Int {
        val base = Leveling.attackDamage(level) + itemBonus + skillBonus
        return if (critical) base + base / 3 else base
    }

    /** Защита гасит удар, но попадание всегда снимает хотя бы 1 здоровье. */
    fun mitigatedDamage(raw: Int, defense: Int, protection: Int): Int =
        maxOf(1, raw - defense - protection)

    fun creepHitDamage(heavy: Boolean): Int = if (heavy) GUARDIAN_DAMAGE else CREEP_ATTACK_DAMAGE
}
