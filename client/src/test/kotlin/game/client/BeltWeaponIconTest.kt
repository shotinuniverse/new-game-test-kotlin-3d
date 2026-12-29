package game.client

import game.shared.InventoryEntry
import game.shared.PlayerEquipment
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.Weapon
import game.shared.WorldSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BeltWeaponIconTest {
    private val shop = listOf(
        ShopEntry(101, "sword", "Меч", 150),
        ShopEntry(102, "knife", "Нож", 2),
        ShopEntry(103, "axe", "Топор", 5),
        ShopEntry(104, "dagger", "Кинжал", 10),
        ShopEntry(105, "pistol", "Пистолет", 250),
    )

    private fun snapshot(
        meleeId: Long? = 11,
        pistolId: Long? = 21,
        rows: List<InventoryEntry> = listOf(InventoryEntry(11, 102, 80)),
        inEquippedList: Boolean = false,
        active: Weapon = Weapon.SWORD,
        shopList: List<ShopEntry> = shop,
    ) = WorldSnapshot(
        selfId = 1,
        players = listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f, weapon = active)),
        shop = shopList,
        inventory = if (inEquippedList) emptyList() else rows,
        equipment = PlayerEquipment(meleeId = meleeId, pistolId = pistolId),
        equippedInventory = if (inEquippedList) rows else emptyList(),
    )

    @Test fun mapsAllWeaponTypesAndBrokenSuffix() {
        assertEquals("hotbar-saber", hotbarWeaponIcon("sword", 50))
        assertEquals("hotbar-knife", hotbarWeaponIcon("knife", 1))
        assertEquals("hotbar-axe", hotbarWeaponIcon("axe", 100))
        assertEquals("hotbar-dagger", hotbarWeaponIcon("dagger", 20))
        assertEquals("hotbar-saber-broken", hotbarWeaponIcon("sword", 0))
        assertEquals("hotbar-knife-broken", hotbarWeaponIcon("knife", 0))
        assertEquals("hotbar-axe-broken", hotbarWeaponIcon("axe", 0))
        assertEquals("hotbar-dagger-broken", hotbarWeaponIcon("dagger", 0))
        assertEquals("hotbar-pistol-broken", hotbarWeaponIcon("pistol", 0))
        assertNull(hotbarWeaponIcon("potion", 0))
    }

    @Test fun followsEquippedInstanceRegardlessOfActiveHandOrHolster() {
        for ((itemId, icon) in listOf(101L to "hotbar-saber", 102L to "hotbar-knife",
            103L to "hotbar-axe", 104L to "hotbar-dagger")) {
            for (active in listOf(Weapon.SWORD, Weapon.HOLSTERED, Weapon.PISTOL)) {
                val snap = snapshot(meleeId = 11, rows = listOf(InventoryEntry(11, itemId, 64)), active = active)
                val melee = beltWeapon(snap, 0, sword = 5, pistol = 5)
                assertEquals(icon, melee?.icon)
                assertEquals(64, melee?.durability)
                assertEquals(11, melee?.invId)
            }
        }
    }

    @Test fun switchesTwoInstancesOfSameTypeWithOwnDurabilityAndRepair() {
        val rowA = InventoryEntry(11, 102, 0)
        val rowB = InventoryEntry(12, 102, 73)
        val both = listOf(rowA, rowB)
        val onA = beltWeapon(snapshot(meleeId = 11, rows = both), 0, 100, 100)
        assertEquals("hotbar-knife-broken", onA?.icon)
        assertEquals(0, onA?.durability)
        val onB = beltWeapon(snapshot(meleeId = 12, rows = both), 0, 100, 100)
        assertEquals("hotbar-knife", onB?.icon)
        assertEquals(73, onB?.durability)
        val repaired = beltWeapon(snapshot(meleeId = 12, rows = listOf(rowA, rowB.copy(durability = 100))), 0, 100, 100)
        assertEquals("hotbar-knife", repaired?.icon)
        assertEquals(100, repaired?.durability)
    }

    @Test fun readsEquippedInstanceFromSnapshotEquippedListWhenAbsentFromBag() {
        val snap = snapshot(rows = listOf(InventoryEntry(11, 103, 0)), inEquippedList = true)
        assertEquals("hotbar-axe-broken", beltWeapon(snap, 0, 100, 100)?.icon)
        val viaWeaponCatalog = snapshot(rows = listOf(InventoryEntry(11, 102, 10)), shopList = emptyList()).copy(
            weapons = listOf(game.shared.WeaponDefinition(102, "knife", 200, 310, 8, false, "H2", 0, 54, 0, 251, 40)),
        )
        assertEquals("hotbar-knife", beltWeapon(viaWeaponCatalog, 0, 100, 100)?.icon)
    }

    @Test fun equippedInventorySurvivesSnapshotCodecRoundTrip() {
        val snap = snapshot(rows = listOf(InventoryEntry(11, 103, 42)), inEquippedList = true)
        val decoded = game.shared.GameProtocol.parseSnapshot(game.shared.GameProtocol.encodeSnapshot(snap))
        assertEquals(listOf(InventoryEntry(11, 103, 42)), decoded.equippedInventory)
        assertEquals("hotbar-axe", beltWeapon(decoded, 0, 100, 100)?.icon)
    }

    @Test fun emptyOrMissingInstanceNeverFallsBackToPhantomSaberOrPreviousItem() {
        val present = listOf(InventoryEntry(11, 104, 50), InventoryEntry(21, 105, 90))
        assertNull(beltWeapon(snapshot(meleeId = null, rows = present), 0, 100, 100))
        assertNull(beltWeapon(snapshot(meleeId = 999, rows = present), 0, 100, 100))
        assertNull(beltWeapon(snapshot(meleeId = 11, pistolId = null, rows = present), 1, 100, 100))
        assertEquals("hotbar-pistol", beltWeapon(snapshot(meleeId = null, pistolId = 21, rows = present), 1, 100, 100)?.icon)
        assertEquals("hotbar-saber", beltWeapon(null, 0, 100, 100)?.icon)
    }
}
