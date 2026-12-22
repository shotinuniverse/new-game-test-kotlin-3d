package game.client

import game.shared.PlayerSnapshot
import game.shared.Terrain
import game.shared.WorldCollision
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExhaustionSyncTest {
    private fun hero() = Player().apply {
        position.set(0f, Terrain.walkingHeight(0f, 0f), 0f)
        onGround = true
    }

    @Test
    fun `sprint exhaustion is not cleared by stale server snapshot at one stamina`() {
        val player = hero()
        player.initializeLocal(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 1.2f))
        player.velocity.set(0f, 0f, -WorldCollision.MAX_HORIZONTAL_SPEED)

        player.update(0.1f, PlayerInput(forward = true, sprint = true), emptyList())
        assertEquals(0f, player.stamina, 0.001f)
        assertTrue(player.exhausted)

        // Окно предсказания прошло, но задержка восстановления ещё не закончилась.
        repeat(9) { player.update(0.05f, PlayerInput(), emptyList()) }

        // Старый сервер не списал последний быстрый шаг: у него остался 1.1 и нет одышки.
        player.applyServerState(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 1.1f, exhausted = false))
        assertTrue(player.exhausted)

        var ticks = 0
        while (player.exhausted && ticks < 200) {
            player.update(0.05f, PlayerInput(), emptyList())
            ticks++
        }
        assertFalse(player.exhausted)
        assertTrue(player.stamina >= 30f, "stamina=${player.stamina}")
    }
}
