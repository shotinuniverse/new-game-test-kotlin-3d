package game.client

import game.shared.*

internal enum class BagCategory(val title: String) {
    ALL("Всё"), WEAPONS("Оружие"), GEAR("Снаряжение"), SUPPLIES("Припасы"), BOOKS("Книги");
    fun includes(type: String): Boolean = when (this) {
        ALL -> true
        WEAPONS -> GameItems.isMeleeWeapon(type) || type == GameItems.PISTOL
        GEAR -> type == GameItems.VEST || type == GameItems.RING
        SUPPLIES -> type == GameItems.PISTOL_AMMO || GameItems.isConsumable(type)
        BOOKS -> SkillBook.forItem(type) != null
    }
}

internal enum class BagSort(val title: String) { NAME("По имени"), PRICE("По цене"), COUNT("По количеству") }

internal data class BagStack(val rows: List<InventoryEntry>, val item: ShopEntry?) {
    val representative get() = rows.minBy { it.invId }
}

internal object BagView {
    fun stacks(rows: List<InventoryEntry>, catalog: List<ShopEntry>, category: BagCategory, sort: BagSort): List<BagStack> {
        val items = catalog.associateBy { it.itemId }
        // Оружие с разной прочностью — разные стопки: игрок видит и продаёт нужный экземпляр.
        val stacks = rows.groupBy { row ->
            val type = items[row.itemId]?.type.orEmpty()
            val durability = if (GameItems.isWeapon(type)) Durability.clamp(row.durability) else Durability.MAX
            row.itemId to durability
        }.map { (key, entries) -> BagStack(entries, items[key.first]) }
            .filter { category.includes(it.item?.type.orEmpty()) }
        val order = when (sort) {
            BagSort.NAME -> compareBy<BagStack> { it.item?.name?.lowercase().orEmpty() }
            BagSort.PRICE -> compareByDescending { it.item?.price ?: 0 }
            BagSort.COUNT -> compareByDescending { it.rows.size }
        }
        return stacks.sortedWith(order.thenBy { it.item?.name.orEmpty() }.thenBy { it.representative.itemId })
    }
}
