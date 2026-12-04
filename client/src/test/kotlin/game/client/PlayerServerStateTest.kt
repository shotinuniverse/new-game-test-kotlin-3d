package game.client

import game.shared.PlayerSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Что клиент берёт с сервера при входе: сохранённые прогресс, здоровье и положение.
 * Дальше всё это клиент считает сам и отдаёт серверу командой STATE — снимок их не трогает.
 */
class PlayerServerStateTest {
    // Снимок сервера о нашем игроке
    private fun serverSays(
        hp: Int = 100, maxHp: Int = 100, gold: Int = 0, xp: Int = 0, level: Int = 1,
        x: Float = 0f, y: Float = 0f, z: Float = 0f, yaw: Float = 0f,
    ) = PlayerSnapshot(1, x, y, z, yaw, hp = hp, maxHp = maxHp, gold = gold, xp = xp, level = level)

    @Test
    fun `join takes saved progress, hp and position from the server`() {
        val player = Player()

        player.adopt(serverSays(hp = 40, maxHp = 120, gold = 15, xp = 25, level = 2, x = 12.5f, y = 0.75f, z = -22.25f, yaw = 1.25f))

        assertEquals(40, player.hp)
        assertEquals(120, player.maxHp)
        assertEquals(2, player.level)
        assertEquals(15, player.gold)
        assertEquals(25, player.xp)
        assertEquals(12.5f, player.position.x, 1e-6f)
        assertEquals(0.75f, player.position.y, 1e-6f)
        assertEquals(-22.25f, player.position.z, 1e-6f)
        assertEquals(1.25f, player.yaw, 1e-6f)
    }
}
