package game.shared

/** code — стабильный битовый селектор комплекта в Wardrobe (DAILY=0, STEALTH=2; 1 — удалённые латы). */
enum class Outfit(val title: String, val code: Int) {
    DAILY("Повседневная", 0), STEALTH("Скрытность", 2)
}

enum class WearSlot(val label: String, private val daily: String, private val shadow: String) {
    HEAD("Голова", "Цилиндр", "Капюшон"),
    SHOULDERS("Плечи", "Эполеты", "Кожаные плечи"),
    PADDING("Нижний слой", "Льняная рубаха", "Тёмная рубаха"),
    CHEST("Корпус", "Суконный сюртук", "Бесшумный жилет"),
    WRISTS("Предплечья", "Манжеты", "Обмотки"),
    HANDS("Кисти", "Перчатки", "Замшевые перчатки"),
    LEGS("Бёдра", "Штаны", "Штаны разведчика"),
    SHINS("Голени", "Гетры", "Кожаные щитки"),
    FEET("Стопы", "Сапоги", "Мягкие сапоги");

    fun nameIn(outfit: Outfit) = when (outfit) {
        Outfit.DAILY -> daily
        Outfit.STEALTH -> shadow
    }
}

/** Persistent format: selector bits 0/2 choose a set, nine unequipped flags per set at shifts 2 and 20.
 * Legacy selector 1 (heavy armour) is migrated to DAILY in V23; STEALTH flags keep their legacy shift 20. */
@JvmInline
value class Wardrobe(val code: Int = 0) {
    init { require(valid(code)) }
    val outfit get() = if (code and 3 == 2) Outfit.STEALTH else Outfit.DAILY
    private val shift get() = 2 + 9 * (code and 3)
    private val removed get() = (code ushr shift) and 511
    val count get() = 9 - removed.countOneBits()
    val protection get() = 0
    val detectionRange get() = if (outfit == Outfit.STEALTH) 8f - count / 3f else 8f

    fun wearing(slot: WearSlot) = removed and (1 shl slot.ordinal) == 0
    fun select(set: Outfit) = Wardrobe((code and 3.inv()) or set.code)
    fun toggle(slot: WearSlot) = Wardrobe(code xor (1 shl (shift + slot.ordinal)))
    fun all(equip: Boolean) = Wardrobe(if (equip) code and (511 shl shift).inv() else code or (511 shl shift))

    companion object {
        fun valid(code: Int): Boolean {
            val sel = code and 3
            return code ushr 29 == 0 && (sel == 0 || sel == 2)
        }
    }
}
