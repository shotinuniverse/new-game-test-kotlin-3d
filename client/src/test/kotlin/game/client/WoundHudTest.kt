package game.client

import game.shared.Wounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WoundHudTest {
    @Test
    fun `icons follow independent limb states and disappear when bleeding ends`() {
        assertNull(WoundHud.armIcon(Wounds.NONE))
        assertNull(WoundHud.legIcon(Wounds.NONE))
        val mixed = Wounds(legSeconds = 10f, armBleedSeconds = 10f)
        assertEquals("bleeding-arm", WoundHud.armIcon(mixed))
        assertEquals("wound-leg", WoundHud.legIcon(mixed))
        val opposite = Wounds(armSeconds = 10f, legBleedSeconds = 10f)
        assertEquals("wound-arm", WoundHud.armIcon(opposite))
        assertEquals("bleeding-leg", WoundHud.legIcon(opposite))
        val bothBleed = Wounds(legBleedSeconds = 10f, armBleedSeconds = 10f)
        assertEquals("bleeding-arm", WoundHud.armIcon(bothBleed))
        assertEquals("bleeding-leg", WoundHud.legIcon(bothBleed))
        assertNull(WoundHud.armIcon(bothBleed.copy(armBleedSeconds = 0f)))
        assertNull(WoundHud.legIcon(bothBleed.copy(legBleedSeconds = 0f)))
    }
}
