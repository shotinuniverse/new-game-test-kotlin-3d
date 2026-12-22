package game.client

import kotlin.test.Test
import kotlin.test.assertContentEquals

class DurabilityHudTest {
    @Test
    fun `durability bands follow the requested thresholds`() {
        assertContentEquals(DurabilityHud.GREEN, DurabilityHud.color(100))
        assertContentEquals(DurabilityHud.GREEN, DurabilityHud.color(91))
        assertContentEquals(DurabilityHud.LIME, DurabilityHud.color(90))
        assertContentEquals(DurabilityHud.LIME, DurabilityHud.color(75))
        assertContentEquals(DurabilityHud.YELLOW_LIME, DurabilityHud.color(74))
        assertContentEquals(DurabilityHud.YELLOW_LIME, DurabilityHud.color(60))
        assertContentEquals(DurabilityHud.YELLOW, DurabilityHud.color(59))
        assertContentEquals(DurabilityHud.YELLOW, DurabilityHud.color(45))
        assertContentEquals(DurabilityHud.ORANGE, DurabilityHud.color(44))
        assertContentEquals(DurabilityHud.ORANGE, DurabilityHud.color(30))
        assertContentEquals(DurabilityHud.RED, DurabilityHud.color(29))
        assertContentEquals(DurabilityHud.RED, DurabilityHud.color(0))
    }
}
