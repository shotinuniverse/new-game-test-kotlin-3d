package game.shared

/**
 * Правила прогрессии, общие для клиента и сервера: сколько опыта даёт новый уровень
 * и что этот уровень даёт. Опыт хранится накопленным итогом, уровень выводится из него.
 */
object Leveling {
    const val MAX_LEVEL = 30

    /** Сколько секунд мёртвый игрок ждёт возрождения в сетевой и одиночной игре. */
    const val RESPAWN_SECONDS = 10f

    /** Сколько опыта нужно, чтобы с уровня [level] перейти на следующий. */
    fun xpToNext(level: Int): Int = 100 + 50 * (level - 1)

    /** Накопленный опыт, с которого начинается уровень [level]. */
    fun xpForLevel(level: Int): Int {
        var total = 0
        for (l in 1 until level.coerceIn(1, MAX_LEVEL)) total += xpToNext(l)
        return total
    }

    /** Уровень для накопленного опыта [xp]; на [MAX_LEVEL] рост останавливается. */
    fun levelForXp(xp: Int): Int {
        var level = 1
        while (level < MAX_LEVEL && xp >= xpForLevel(level + 1)) level++
        return level
    }

    /** Доля опыта, набранная до следующего уровня: 0..1; на максимальном уровне — 1. */
    fun progressToNext(xp: Int): Float {
        val level = levelForXp(xp)
        if (level >= MAX_LEVEL) return 1f
        return ((xp - xpForLevel(level)).toFloat() / xpToNext(level)).coerceIn(0f, 1f)
    }

    /** Максимальное здоровье игрока уровня [level]. */
    fun maxHp(level: Int): Int = 100 + 20 * (level.coerceAtLeast(1) - 1)

    /** Урон игрока уровня [level]: базовый урон выбранного оружия плюс прибавка за уровни после первого. */
    fun attackDamage(level: Int, baseDamage: Int = 25): Int = baseDamage + 5 * (level.coerceAtLeast(1) - 1)
}
