package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DurabilityTest {
    @Test
    fun `wear lowers condition and broken weapon stops working`() {
        assertEquals(100, Durability.MAX)
        assertEquals(99, Durability.wear(100, 1))
        assertEquals(0, Durability.wear(0, 5))
        assertEquals(98, Durability.wear(100, Durability.PISTOL_SHOT_WEAR))
        assertEquals(Durability.Condition.SOUND, Durability.condition(100))
        assertEquals(Durability.Condition.USED, Durability.condition(74))
        assertEquals(Durability.Condition.DAMAGED, Durability.condition(49))
        assertEquals(Durability.Condition.WORN, Durability.condition(24))
        assertEquals(Durability.Condition.BROKEN, Durability.condition(0))
        assertTrue(Durability.isBroken(0))
        assertFalse(Durability.isBroken(1))
    }

    @Test
    fun `condition predictably lowers combat value`() {
        assertEquals(1f, Durability.factor(100))
        assertEquals(0.85f, Durability.factor(50))
        assertEquals(0.5f, Durability.factor(10))
        assertEquals(0f, Durability.factor(0))
        assertEquals(25, Durability.meleeDamage(25, 100))
        assertEquals(21, Durability.meleeDamage(25, 50))
        assertEquals(12, Durability.meleeDamage(25, 10))
        assertEquals(1f, Durability.spreadMultiplier(100), 0.0001f)
        assertEquals(1.225f, Durability.spreadMultiplier(50), 0.0001f)
        assertEquals(2.5f, Durability.spreadMultiplier(0), 0.0001f)
        assertEquals(0, GameItems.statsOf(GameItems.SWORD, 50).damage)
        assertEquals(0, GameItems.statsOf(GameItems.VEST, 0).defense)
        assertTrue(GameItems.isMeleeWeapon(GameItems.KNIFE) && GameItems.isMeleeWeapon(GameItems.AXE) && GameItems.isMeleeWeapon(GameItems.DAGGER))
    }

    @Test
    fun `repair and resale prices are predictable`() {
        assertEquals(0, Durability.repairCost(100, 150))
        assertEquals(75, Durability.repairCost(0, 150))
        assertEquals(38, Durability.repairCost(50, 150))
        assertEquals(39, Durability.repairCost(49, 150))
        assertEquals(30, Durability.repairCost(50, 120))
        assertEquals(0, Durability.sellPrice(150, 0))
        assertEquals(75, Durability.sellPrice(150, 100))
        assertEquals(23, Durability.sellPrice(150, 30))
        assertEquals(50, Durability.sellPrice(100, 100))
    }
}
