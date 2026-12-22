package game.shared

/**
 * Боевая стойка героя. Общая для сервера, одиночной игры и клиентского отображения.
 * Стойка не отменяет замах, удар, перезарядку или восстановление: она лишь меняет
 * цену и результат следующих действий.
 */
enum class CombatStance(val title: String) {
    /** Обычные правила без надбавок и штрафов. */
    NEUTRAL("Равновесие"),
    /** Сильнее бьёт, но хуже закрывается обычным блоком. */
    AGGRESSIVE("Натиск"),
    /** Лучше переносит и гасит урон, но бьёт слабее. */
    DEFENSIVE("Оборона"),
}

/** Правила стоек. Все числа здесь, чтобы клиент и сервер считали одинаково. */
object StanceRules {
    /** Цена каждой смены стойки. Списывается один раз и не возвращается. */
    const val SWITCH_COST = 10f
    /** После смены следующая доступна не раньше чем через это время. */
    const val SWITCH_COOLDOWN_SECONDS = 0.35f
    const val AGGRESSIVE_DAMAGE_PERCENT = 125
    const val DEFENSIVE_DAMAGE_PERCENT = 85
    const val DEFENSIVE_TAKEN_PERCENT = 85
    const val AGGRESSIVE_BLOCK_PERCENT = 50
    const val NEUTRAL_BLOCK_PERCENT = 75
    const val DEFENSIVE_BLOCK_PERCENT = 85

    fun nanos(seconds: Float): Long = (seconds * 1_000_000_000f).toLong()

    /** Смена стоит сил, недоступна в одышке и имеет общий откат. */
    fun canSwitch(stamina: Float, exhausted: Boolean, now: Long, readyAt: Long): Boolean =
        now >= readyAt && StaminaRules.canPay(stamina, exhausted, SWITCH_COST)

    fun readyAt(now: Long): Long = now + nanos(SWITCH_COOLDOWN_SECONDS)

    /** Исходящий урон оружия: стойка бойца в начале замаха или в момент выстрела. */
    fun outgoingDamage(base: Int, stance: CombatStance): Int = when (stance) {
        CombatStance.NEUTRAL -> base
        CombatStance.AGGRESSIVE -> percent(base, AGGRESSIVE_DAMAGE_PERCENT)
        CombatStance.DEFENSIVE -> percent(base, DEFENSIVE_DAMAGE_PERCENT)
    }

    /** Входящий урон после брони и одежды. Оборона смягчает его на 15%. */
    fun incomingDamage(base: Int, stance: CombatStance): Int = when (stance) {
        CombatStance.DEFENSIVE -> percent(base, DEFENSIVE_TAKEN_PERCENT)
        else -> base
    }

    /** Доля урона, которую поглощает обычный фронтальный блок. */
    fun blockAbsorbPercent(stance: CombatStance): Int = when (stance) {
        CombatStance.NEUTRAL -> NEUTRAL_BLOCK_PERCENT
        CombatStance.AGGRESSIVE -> AGGRESSIVE_BLOCK_PERCENT
        CombatStance.DEFENSIVE -> DEFENSIVE_BLOCK_PERCENT
    }

    /** Поглощённая блоком часть урона с округлением вниз, как и раньше. */
    fun blockedDamage(damage: Int, stance: CombatStance): Int =
        if (damage <= 0) 0 else damage * blockAbsorbPercent(stance) / 100

    private fun percent(base: Int, percent: Int): Int =
        if (base <= 0) 0 else maxOf(1, base * percent / 100)
}
