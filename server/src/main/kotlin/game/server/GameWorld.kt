package game.server

import game.shared.PlayerSnapshot
import game.shared.WorldSnapshot
import kotlin.math.cos
import kotlin.math.sin
import org.springframework.stereotype.Component

@Component
class GameWorld {
    private val players = LinkedHashMap<Long, SimPlayer>()
    private var nextId = 1L
    private var clock: () -> Long = System::nanoTime

    fun join(): WorldSnapshot = synchronized(players) {
        val id = nextId++
        val index = players.size
        players[id] = SimPlayer(
            id = id,
            x = (index % 5) * SPAWN_SPACING,
            y = 0f,
            z = (index / 5) * SPAWN_SPACING,
            yaw = 0f,
            updatedAt = clock(),
        )
        snapshot(id)
    }

    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? = synchronized(players) {
        val player = players[playerId] ?: return null
        val now = clock()
        val dt = ((now - player.updatedAt) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT)
        player.updatedAt = now
        player.yaw += turn * TURN_SPEED * dt
        val yaw = player.yaw
        player.x = (player.x + (sin(yaw) * forward + cos(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)
        player.z = (player.z + (-cos(yaw) * forward + sin(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)
        snapshot(playerId)
    }

    fun leave(playerId: Long): Boolean = synchronized(players) {
        players.remove(playerId) != null
    }

    internal fun setClockForTest(clock: () -> Long) {
        this.clock = clock
    }

    private fun snapshot(selfId: Long) = WorldSnapshot(
        selfId = selfId,
        players = players.values.map { player ->
            PlayerSnapshot(player.id, player.x, player.y, player.z, player.yaw)
        },
    )

    private class SimPlayer(
        val id: Long,
        var x: Float,
        var y: Float,
        var z: Float,
        var yaw: Float,
        var updatedAt: Long,
    )

    private companion object {
        const val SPEED = 3f
        const val TURN_SPEED = 1.5f
        const val MAX_DT = 0.1f
        const val SPAWN_SPACING = 2.5f
        const val LIMIT = 7.5f
    }
}
