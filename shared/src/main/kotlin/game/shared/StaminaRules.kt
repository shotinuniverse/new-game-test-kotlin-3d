package game.shared

/**
 * Общие правила выносливости, уклонения и восстановления сил.
 *
 * Клиент применяет их для предсказания, чтобы управление не ждало ответа сети.
 * Последнее слово за сервером: он сам списывает стоимость и сообщает итог в снимке.
 */
object StaminaRules {
    const val MAX = 100f
    const val DODGE_COST = 25f
    const val DODGE_SECONDS = 0.28f
    const val DODGE_COOLDOWN_SECONDS = 0.85f
    const val RECOVERY_DELAY_SECONDS = 1.25f
    const val SPRINT_DRAIN_PER_SECOND = 12.5f
    const val IDLE_RECOVERY_PER_SECOND = 20f
    const val MOVING_RECOVERY_PER_SECOND = 12f
    /** С этой отметки одышка проходит. */
    const val EXHAUSTION_CLEAR = 30f
    /** Быстрее этого обычный шаг не идёт: всё, что скорее, — бег или уклонение. */
    const val SPRINT_SPEED_THRESHOLD = 0.05f

    fun nanos(seconds: Float): Long = (seconds * 1_000_000_000f).toLong()

    /**
     * Одышка включается только на нуле и держится, пока запас сил
     * не восстановится до [EXHAUSTION_CLEAR].
     */
    fun exhaustionState(stamina: Float, wasExhausted: Boolean): Boolean =
        (wasExhausted || stamina <= 0f) && stamina < EXHAUSTION_CLEAR

    fun canPay(stamina: Float, exhausted: Boolean, cost: Float): Boolean =
        !exhausted && stamina >= cost

    fun canDodge(stamina: Float, exhausted: Boolean): Boolean =
        canPay(stamina, exhausted, DODGE_COST)

    fun recoveryPerSecond(idle: Boolean): Float =
        if (idle) IDLE_RECOVERY_PER_SECOND else MOVING_RECOVERY_PER_SECOND
}
