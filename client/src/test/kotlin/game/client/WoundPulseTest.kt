package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WoundPulseTest {
    @Test
    fun `the flush rises quickly, stays visible, then leaves the arm`() {
        assertEquals(0f, WoundPulse.flush(0f))
        assertEquals(0f, WoundPulse.flush(WoundPulse.DURATION))
        val peak = WoundPulse.flush(0.12f)
        assertTrue(peak > 0.7f, "peak flush=$peak")
        assertTrue(WoundPulse.flush(0.60f) > 0.15f)
        assertTrue(WoundPulse.flush(1.02f) < peak)
    }

    @Test
    fun `a miss starts the arm pulse and death clears it`() {
        val player = Player()
        player.pulseWoundedArm()
        player.updateAnimations(0.12f)
        assertTrue(player.woundArmFlush() > 0.7f)
        player.applyServerState(
            game.shared.PlayerSnapshot(1, 0f, 0f, 0f, 0f, isDead = true, respawnCount = 1),
        )
        assertEquals(0f, player.woundArmFlush())
    }
}
