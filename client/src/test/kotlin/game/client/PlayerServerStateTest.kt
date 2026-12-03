package game.client

import game.shared.PlayerSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Что клиент берёт с сервера, а что считает сам: прогресс приходит с сервера,
 * здоровье, смерть и положение — локальные (крипы бьют на клиенте).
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

    @Test
    fun `server snapshot does not undo creep damage or death`() {
        val player = Player()
        // Крипы убили игрока; сервер об этом ещё не знает и в снимке отвечает «полностью здоров»
        player.hp = 0
        player.isDead = true
        player.respawnTimer = 7.5f
        player.position.set(4f, 0f, -3f)

        player.syncProgress(serverSays())

        assertEquals(0, player.hp)
        assertTrue(player.isDead)
        assertEquals(7.5f, player.respawnTimer, 1e-6f)
        assertEquals(4f, player.position.x, 1e-6f)
        assertEquals(-3f, player.position.z, 1e-6f)
    }

    @Test
    fun `progress still comes from the server`() {
        val player = Player()
        player.hp = 60

        player.syncProgress(serverSays(gold = 30, xp = 50))

        assertEquals(30, player.gold)
        assertEquals(50, player.xp)
        assertEquals(60, player.hp)
    }

    @Test
    fun `hp never stays above the max hp reported by the server`() {
        // Локально повысился до 2 уровня и подлечился
        val player = Player().apply { level = 2; maxHp = 120; hp = 120 }

        // Сервер этот уровень не начислил: его крип ещё жив
        player.syncProgress(serverSays(maxHp = 100, level = 1))

        assertEquals(1, player.level)
        assertEquals(100, player.maxHp)
        assertEquals(100, player.hp)
    }
}
