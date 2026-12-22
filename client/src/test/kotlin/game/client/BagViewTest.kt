package game.client

import game.shared.*
import kotlin.test.*

class BagViewTest {
    private val catalog = listOf(
        ShopEntry(1,GameItems.SWORD,"Меч",150),
        ShopEntry(2,GameItems.PISTOL_AMMO,"Пуля",5),
        ShopEntry(3,"book_locks","Книга",60))
    private val rows = listOf(InventoryEntry(12,2),InventoryEntry(11,2),InventoryEntry(13,1),InventoryEntry(14,3))
    @Test fun stacksKeepIndividualIdsAndDoNotChangeInventory() {
        val stacks = BagView.stacks(rows,catalog,BagCategory.ALL,BagSort.COUNT)
        assertEquals(2,stacks.first().rows.size)
        assertEquals(11,stacks.first().representative.invId)
        assertEquals(rows.toSet(),stacks.flatMap { it.rows }.toSet())
        val used = rows.filterNot { it.invId == stacks.first().representative.invId }
        assertEquals(1,BagView.stacks(used,catalog,BagCategory.SUPPLIES,BagSort.NAME).single().rows.size)
    }
    @Test fun filteringAndSortingUseCatalogWithoutLosingUnknownItems() {
        assertEquals(1,BagView.stacks(rows,catalog,BagCategory.BOOKS,BagSort.NAME).size)
        assertEquals(1,BagView.stacks(rows,catalog,BagCategory.WEAPONS,BagSort.NAME).size)
        assertEquals(150,BagView.stacks(rows,catalog,BagCategory.ALL,BagSort.PRICE).first().item!!.price)
        assertEquals(4,BagView.stacks(rows+InventoryEntry(15,99),catalog,BagCategory.ALL,BagSort.NAME).size)
    }
    @Test fun weaponsWithDifferentDurabilityFormSeparateStacks() {
        val swords = listOf(
            InventoryEntry(21, 1, durability = 80),
            InventoryEntry(22, 1, durability = 80),
            InventoryEntry(23, 1, durability = 20),
        )
        val stacks = BagView.stacks(swords, catalog, BagCategory.WEAPONS, BagSort.NAME)
        assertEquals(2, stacks.size)
        val worn = stacks.single { stack -> stack.rows.size == 1 }
        assertEquals(23, worn.rows.single().invId)
        assertEquals(20, worn.rows.single().durability)
        val sound = stacks.single { stack -> stack.rows.size == 2 }
        assertEquals(setOf(21L, 22L), sound.rows.map { it.invId }.toSet())
        assertTrue(sound.rows.all { it.durability == 80 })
        assertEquals(21, sound.representative.invId)
    }
}
