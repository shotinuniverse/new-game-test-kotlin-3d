package game.shared

/**
 * Предметы и торговец: что даёт каждый тип предмета и где стоит лавка.
 * Сами предметы (имена, цены) лежат в базе и приходят клиенту в снимке (ShopEntry);
 * бонус выводится из предметов, которые игрок держит, — на клиенте и на сервере порознь.
 */
object GameItems {
    /** Что даёт предмет, пока лежит у игрока; [heal] — разовый эффект «Использовать». */
    data class Stats(val defense: Int = 0, val damage: Int = 0, val hp: Int = 0, val heal: Int = 0) {
        operator fun plus(other: Stats) = Stats(
            defense = defense + other.defense,
            damage = damage + other.damage,
            hp = hp + other.hp,
            heal = heal + other.heal,
        )

        companion object {
            val NONE = Stats()
        }
    }

    const val ARMOR = "armor"
    const val SWORD = "sword"
    const val PISTOL = "pistol"
    const val POTION = "potion"
    const val BANDAGE = "bandage"
    const val PISTOL_AMMO = "pistol_ammo"
    const val RING = "ring"

    private val STATS = mapOf(
        ARMOR to Stats(defense = 5),
        SWORD to Stats(damage = 10),
        POTION to Stats(heal = 50),
        RING to Stats(defense = 2, damage = 3, hp = 20),
    )

    fun statsOf(type: String): Stats = STATS[type] ?: Stats.NONE

    fun isWeapon(type: String): Boolean = type == SWORD || type == PISTOL

    /** Бонус оружия слабеет вместе с прочностью этого экземпляра. */
    fun statsOf(type: String, durability: Int): Stats {
        val base = statsOf(type)
        if (!isWeapon(type)) return base
        return base.copy(damage = (base.damage * Durability.factor(durability)).toInt())
    }

    /** Короткое описание для подсказки в интерфейсе. */
    fun descriptionOf(type: String): String = when (type) {
        ARMOR -> "защита +5"
        SWORD -> "урон +10"
        POTION -> "лечит +50"
        BANDAGE -> "снимает рану, а кровь останавливает и оставляет перевязанную рану"
        PISTOL_AMMO -> "Один выстрел из кремневого пистолета"
        RING -> "защ+2 урон+3 хп+20"
        else -> SkillBook.forItem(type)?.let { "Обучение • ${it.skill.title}" }.orEmpty()
    }

    /** Сумма бонусов по набору типов предметов (каждый предмет считается отдельно). */
    fun bonusOf(types: Iterable<String>): Stats = types.fold(Stats.NONE) { sum, type -> sum + statsOf(type) }

    /** Сумма бонусов по конкретным экземплярам: типу и его прочности. */
    fun bonusOfInstances(items: Iterable<Pair<String, Int>>): Stats =
        items.fold(Stats.NONE) { sum, (type, durability) -> sum + statsOf(type, durability) }

    /** Расходник — исчезает при использовании. */
    fun isConsumable(type: String): Boolean = statsOf(type).heal > 0 || type == BANDAGE

    fun treatsWounds(type: String): Boolean = type == BANDAGE

    /** Торговец покупает предмет обратно за половину цены. */
    fun sellPrice(price: Int): Int = price / 2

    // Лавка торговца: прилавок стоит в этой точке, торговать можно не отходя
    const val MERCHANT_ID = 1002L
    const val MERCHANT_X = -9f
    const val MERCHANT_Z = 45.6f
    const val TRADE_RANGE = 4f

    fun isNearMerchant(x: Float, z: Float): Boolean {
        val dx = x - MERCHANT_X
        val dz = z - MERCHANT_Z
        return WorldCollision.Building.SHOP.inside(x,z) && dx * dx + dz * dz <= TRADE_RANGE * TRADE_RANGE
    }
}
