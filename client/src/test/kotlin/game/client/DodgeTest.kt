package game.client

import game.shared.Terrain
import kotlin.test.*

class DodgeTest {
    private fun hero() = Player().apply {
        position.set(0f,Terrain.walkingHeight(0f,0f),0f)
        onGround = true
    }
    @Test fun dodgeConsumesStaminaMovesBackwardsAndHasCooldown() {
        val player = hero()
        assertTrue(player.dodge(PlayerInput()))
        assertEquals(75f,player.stamina)
        assertFalse(player.dodge(PlayerInput()))
        repeat(12) { player.update(0.02f,PlayerInput(),emptyList()) }
        assertTrue(player.position.z > 0.2f)
        assertTrue(player.position.z < 2f)
        assertTrue(kotlin.math.abs(player.position.x) < 0.01f)
        assertFalse(player.dodge(PlayerInput()))
    }
    @Test fun dodgeRequiresGroundAndCannotStartWhileBlocking() {
        val player = hero()
        player.onGround = false
        assertFalse(player.dodge(PlayerInput()))
        player.onGround = true
        player.blocking = true
        assertFalse(player.dodge(PlayerInput()))
        assertEquals(100f,player.stamina)
    }
}
