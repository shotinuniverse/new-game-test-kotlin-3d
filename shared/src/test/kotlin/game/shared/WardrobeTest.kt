package game.shared

import kotlin.test.*

class WardrobeTest {
    @Test fun independentLayers() {
        val armor = Wardrobe().select(Outfit.ARMOR)
        assertEquals(5,armor.protection)
        for (slot in WearSlot.entries) {
            val partial = armor.toggle(slot)
            assertFalse(partial.wearing(slot))
            assertEquals(8,partial.count)
            assertEquals(4,partial.protection)
            val shadow = partial.select(Outfit.STEALTH)
            assertEquals(5f,shadow.detectionRange)
            assertEquals(9,shadow.count)
            assertEquals(8f,shadow.all(false).detectionRange)
            assertEquals(partial,shadow.select(Outfit.ARMOR))
            assertEquals(0,partial.all(false).protection)
            assertEquals(armor,partial.all(true))
        }
    }
}
