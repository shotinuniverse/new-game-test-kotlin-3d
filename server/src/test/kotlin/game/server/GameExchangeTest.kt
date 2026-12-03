package game.server

import game.server.entities.Player
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.shared.GameProtocol
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicLong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class GameExchangeTest {
    private val clock = AtomicLong(1_000_000_000L)
    private val nextPlayerId = AtomicLong()
    private val world = GameWorld(playerRepo(), movementLogRepo()).also { it.setClockForTest(clock::get) }
    private val mvc = MockMvcBuilders.standaloneSetup(GameController(world)).build()

    @Test
    fun `two clients share the server player list after a move`() {
        val first = snapshot(exchange("JOIN"))
        val second = snapshot(exchange("JOIN"))
        assertNotEquals(first.selfId, second.selfId)
        assertEquals(listOf(first.selfId, second.selfId), second.players.map { it.id })
        assertEquals(0f, second.players.first { it.id == first.selfId }.x)
        assertEquals(2.5f, second.players.first { it.id == second.selfId }.x)

        clock.addAndGet(100_000_000L)
        val movedBody = exchange(GameProtocol.moveRequest(first.selfId, 1, 0, 0))
        val moved = snapshot(movedBody)
        val mover = moved.players.first { it.id == first.selfId }
        assertTrue(mover.z < -0.2f) { "Expected forward motion, z=${mover.z}" }
        assertEquals(2.5f, moved.players.first { it.id == second.selfId }.x, 0.001f)

        val seenByOther = exchange(GameProtocol.moveRequest(second.selfId, 0, 0, 0))
        assertEquals(playerLines(movedBody), playerLines(seenByOther))
    }

    @Test
    fun `pose is stored and seen by other players`() {
        val joined = snapshot(exchange("JOIN"))
        val other = snapshot(exchange("JOIN")).selfId

        val posed = snapshot(exchange(GameProtocol.poseRequest(joined.selfId, 1.5f, 0.75f, -2.25f, 1.25f)))
        val me = posed.players.first { it.id == joined.selfId }
        assertEquals(1.5f, me.x, 0.001f)
        assertEquals(0.75f, me.y, 0.001f)
        assertEquals(-2.25f, me.z, 0.001f)
        assertEquals(1.25f, me.yaw, 0.001f)

        clock.addAndGet(100_000_000L)
        val seenByOther = snapshot(exchange(GameProtocol.moveRequest(other, 0, 0, 0)))
        assertEquals(me, seenByOther.players.first { it.id == joined.selfId })

        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("POSE 99 1 0 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("POSE 1 a 0 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("POSE 1 NaN 0 0 0"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `unknown player and malformed command are rejected`() {
        exchange("JOIN")
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("MOVE 99 1 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("HELLO"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("MOVE 1 2 0 0"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `leave removes the player from later snapshots`() {
        val joined = snapshot(exchange("JOIN"))
        val body = exchange(GameProtocol.leaveRequest(joined.selfId))
        assertEquals("OK", body)
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.moveRequest(joined.selfId, 0, 0, 0)),
        ).andExpect(status().isBadRequest)
        val other = snapshot(exchange("JOIN"))
        assertTrue(other.players.none { it.id == joined.selfId })
    }

    @Test
    fun `kills grant xp and raise the level`() {
        val me = snapshot(exchange("JOIN")).selfId

        // В каждом углу квадрата 5×5 стоит крип: подходим и добиваем четырьмя ударами
        for ((x, z) in listOf(5f to 5f, -5f to 5f, 5f to -5f, -5f to -5f)) {
            exchange(GameProtocol.poseRequest(me, x, 0f, z, 0f))
            repeat(4) { exchange(GameProtocol.attackRequest(me)) }
        }

        val self = snapshot(exchange(GameProtocol.poseRequest(me, 0f, 0f, 0f, 0f))).players.first { it.id == me }
        assertEquals(100, self.xp)
        assertEquals(2, self.level)
        assertEquals(120, self.maxHp)
        assertEquals(120, self.hp)
        assertEquals(60, self.gold)
    }

    private fun exchange(message: String): String =
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(message))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

    private fun snapshot(body: String) = GameProtocol.parseSnapshot(body)

    private fun playerLines(body: String) = body.trim().lines().drop(1)

    // Мир без базы: JOIN выдаёт id из счётчика, записи о движении никуда не уходят
    private fun playerRepo(): PlayerRepository = stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> (args!![0] as Player).copy(id = nextPlayerId.incrementAndGet())
            "existsByUsername" -> false
            else -> error("$method is not stubbed")
        }
    }

    private fun movementLogRepo(): MovementLogRepository = stub(MovementLogRepository::class.java) { method, args ->
        when (method) {
            "save" -> args!![0]
            else -> error("$method is not stubbed")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>, answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> answer(method.name, args) } as T
}
