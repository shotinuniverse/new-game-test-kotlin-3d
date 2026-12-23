package game.shared

/**
 * Прочность оружия: износ, влияние состояния на бой и цена ремонта.
 * Правила общие для сервера, клиента и одиночной игры.
 */
object Durability {
    const val MAX = 100
    const val SWORD_HIT_WEAR = 1
    const val PARRY_WEAR = 1
    const val PISTOL_SHOT_WEAR = 2
    const val BASE_SWORD_PRICE = 150
    const val BASE_PISTOL_PRICE = 120

    enum class Condition(val title: String, val factor: Float) {
        BROKEN("сломано", 0f),
        WORN("ветхое", 0.5f),
        DAMAGED("изношенное", 0.7f),
        USED("поношенное", 0.85f),
        SOUND("крепкое", 1f),
    }

    fun clamp(value: Int): Int = value.coerceIn(0, MAX)

    fun wear(current: Int, amount: Int): Int =
        (clamp(current) - amount.coerceAtLeast(0)).coerceAtLeast(0)

    fun condition(current: Int): Condition {
        val value = clamp(current)
        return when {
            value <= 0 -> Condition.BROKEN
            value < 25 -> Condition.WORN
            value < 50 -> Condition.DAMAGED
            value < 75 -> Condition.USED
            else -> Condition.SOUND
        }
    }

    fun factor(current: Int): Float = condition(current).factor

    /** Низкая прочность разбрасывает пулю шире: от 1.0 до 1.75. */
    fun spreadMultiplier(current: Int): Float = 1f + (1f - factor(current)) * 1.5f

    fun meleeDamage(base: Int, current: Int): Int =
        maxOf(0, (base * factor(current)).toInt())

    /** Половина цены предмета пропорционально недостающей прочности, с округлением вверх. */
    fun repairCost(current: Int, basePrice: Int): Int {
        val missing = (MAX - clamp(current)).coerceAtLeast(0)
        if (missing == 0 || basePrice <= 0) return 0
        return ((missing.toLong() * basePrice + MAX * 2L - 1L) / (MAX * 2L)).toInt()
    }

    /** Продажная цена изношенного экземпляра ниже половины цены нового. */
    fun sellPrice(basePrice: Int, current: Int): Int {
        if (basePrice <= 0) return 0
        val full = GameItems.sellPrice(basePrice)
        return ((full.toLong() * clamp(current) + MAX - 1L) / MAX).toInt()
    }

    fun isBroken(current: Int): Boolean = clamp(current) <= 0
}
