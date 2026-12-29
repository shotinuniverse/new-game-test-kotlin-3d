package game.shared

import kotlin.test.*

class WardrobeTest {
    @Test fun independentLayersAndLegacyBitLayout() {
        val daily = Wardrobe().select(Outfit.DAILY)
        assertEquals(0, daily.protection)
        for (slot in WearSlot.entries) {
            val partial = daily.toggle(slot)
            assertFalse(partial.wearing(slot))
            assertEquals(8, partial.count)
            assertEquals(0, partial.protection)
            val shadow = partial.select(Outfit.STEALTH)
            assertEquals(5f, shadow.detectionRange)
            assertEquals(9, shadow.count)
            assertEquals(8f, shadow.all(false).detectionRange)
            assertEquals(partial, shadow.select(Outfit.DAILY))
            assertEquals(daily, partial.all(false).all(true))
        }
    }

    @Test fun stealthFlagsStayAtLegacyShiftAndHeavyArmorSelectorRejected() {
        val shadow = Wardrobe().select(Outfit.STEALTH).toggle(WearSlot.HANDS)
        assertEquals(Outfit.STEALTH, shadow.outfit)
        assertEquals(2, shadow.code and 3)
        val rawShift = (shadow.code ushr 20) and 511
        assertEquals(1 shl WearSlot.HANDS.ordinal, rawShift)
        assertTrue(Wardrobe.valid(shadow.code))
        assertFalse(Wardrobe.valid(1))
        assertFalse(Wardrobe.valid(3))
        assertFailsWith<IllegalArgumentException> { Wardrobe(1) }
    }
}
