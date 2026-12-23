package game.client

import org.joml.Vector3f
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuildDoorsTest {
    @Test fun swingOpenWhenTheHeroApproachesAndBlockWhileClosed() {
        val doors = GuildDoors()
        assertEquals(2, doors.blockingBoxes().size)
        assertEquals(0f, doors.angle(0))
        val shopEntrance = Vector3f(-9f, 0f, 39.2f)
        assertTrue(doors.near(0, shopEntrance))
        assertFalse(doors.near(1, shopEntrance))
        repeat(30) { doors.update(1f / 60f, 0, true) }
        assertTrue(doors.passable(0), "shop doors should open after ~0.5 s next to the portal")
        assertFalse(doors.passable(1))
        assertFalse(doors.blockingBoxes().any { kotlin.math.abs(it.centerX() + 9f) < 0.01f })
        repeat(120) { doors.update(1f / 60f, 0, false) }
        assertFalse(doors.passable(0), "shop doors swing shut after the hero leaves")
        assertEquals(2, doors.blockingBoxes().size)
    }
}
