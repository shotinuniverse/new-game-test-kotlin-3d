package game.shared

enum class Outfit(val title: String) {
    DAILY("Повседневная"), ARMOR("Броня"), STEALTH("Скрытность")
}

enum class WearSlot(val label: String, private val daily: String, private val plate: String, private val shadow: String) {
    HEAD("Голова", "Цилиндр", "Шлем с забралом", "Капюшон"),
    SHOULDERS("Плечи", "Эполеты", "Наплечники", "Кожаные плечи"),
    PADDING("Нижний слой", "Льняная рубаха", "Стёганый поддоспешник", "Тёмная рубаха"),
    CHEST("Корпус", "Суконный сюртук", "Стальная кираса", "Бесшумный жилет"),
    WRISTS("Предплечья", "Манжеты", "Наручи", "Обмотки"),
    HANDS("Кисти", "Перчатки", "Латные перчатки", "Замшевые перчатки"),
    LEGS("Бёдра", "Штаны", "Поножи", "Штаны разведчика"),
    SHINS("Голени", "Гетры", "Наголенники", "Кожаные щитки"),
    FEET("Стопы", "Сапоги", "Сабатоны", "Мягкие сапоги");

    fun nameIn(outfit: Outfit) = when (outfit) {
        Outfit.DAILY -> daily
        Outfit.ARMOR -> plate
        Outfit.STEALTH -> shadow
    }
}

/** Persistent format: low two bits select a set, then nine unequipped flags per set.
 * Zero gives existing players the complete everyday set. Do not reorder the enums. */
@JvmInline
value class Wardrobe(val code: Int = 0) {
    init { require(valid(code)) }
    val outfit get() = Outfit.entries[code and 3]
    private val shift get() = 2 + 9 * outfit.ordinal
    private val removed get() = (code ushr shift) and 511
    val count get() = 9 - removed.countOneBits()
    val protection get() = if (outfit == Outfit.ARMOR) (count + 1) / 2 else 0
    val detectionRange get() = if (outfit == Outfit.STEALTH) 8f - count / 3f else 8f

    fun wearing(slot: WearSlot) = removed and (1 shl slot.ordinal) == 0
    fun select(set: Outfit) = Wardrobe((code and 3.inv()) or set.ordinal)
    fun toggle(slot: WearSlot) = Wardrobe(code xor (1 shl (shift + slot.ordinal)))
    fun all(equip: Boolean) = Wardrobe(if (equip) code and (511 shl shift).inv() else code or (511 shl shift))

    companion object {
        fun valid(code: Int) = code ushr 29 == 0 && (code and 3) < 3
    }
}
