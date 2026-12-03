package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class GameProtocolTest {
    @Test
    fun `level travels in alive and dead player lines`() {
        val alive = PlayerSnapshot(1, 1f, 2f, 3f, 0.5f, hp = 80, maxHp = 120, gold = 15, xp = 125, level = 2)
        val dead = PlayerSnapshot(2, 1f, 2f, 3f, 0.5f, isDead = true, respawnTimer = 3.5f, level = 7)
        val body = GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(alive, dead)))

        val parsed = GameProtocol.parseSnapshot(body)

        assertEquals(listOf(alive, dead), parsed.players)
    }

    @Test
    fun `snapshot without level is read as level one`() {
        // Формат до появления уровня: живой игрок и мёртвый с таймером возрождения
        val parsed = GameProtocol.parseSnapshot("1\n7 1 2 3 0.5 80 100 15 125 0\n8 1 2 3 0.5 0 100 0 0 1 4.25")

        assertEquals(listOf(1, 1), parsed.players.map { it.level })
        assertEquals(4.25f, parsed.players[1].respawnTimer, 1e-6f)
    }
}
