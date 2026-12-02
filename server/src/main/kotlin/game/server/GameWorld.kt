package game.server

import game.server.entities.MovementLog
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.entities.Player
import game.shared.PlayerSnapshot
import game.shared.WorldSnapshot
import kotlin.math.cos
import kotlin.math.sin
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component
class GameWorld(
    private val playerRepo: PlayerRepository,
    private val movementLogRepo: MovementLogRepository,
) {
    private val players = LinkedHashMap<Long, SimPlayer>()
    private var nextId = 1L
    private var clock: () -> Long = System::nanoTime

    @Transactional
    fun login(username: String): Player? {
        // Ранний возврат: save(null) бросает исключение, а контроллер
        // ожидает null -> 400 "Invalid credentials"
        val player = playerRepo.findByUsername(username) ?: return null
        player.lastLogin = java.time.ZonedDateTime.now()
        return playerRepo.save(player)
    }

    @Transactional
    fun register(username: String, passwordHash: String, displayName: String): Player? {
        if (playerRepo.existsByUsername(username)) return null
        val player = Player(
            username = username,
            passwordHash = passwordHash,
            displayName = displayName,
        )
        return playerRepo.save(player)
    }

    @Transactional
    fun join(playerId: Long): WorldSnapshot? {
        val actualPlayerId = if (playerId == 0L) {
            val player = Player(
                username = "player_${nextId}",
                passwordHash = "",
                displayName = "Player $nextId",
            )
            playerRepo.save(player).id
        } else {
            playerRepo.findById(playerId).orElse(null)?.id ?: return null
        }

        val index = players.size
        val player = SimPlayer(
            id = actualPlayerId,
            x = (index % 5) * SPAWN_SPACING,
            y = 0f,
            z = (index / 5) * SPAWN_SPACING,
            yaw = 0f,
            updatedAt = clock(),
        )
        players[actualPlayerId] = player
        return snapshot(actualPlayerId)
    }

    @Transactional
    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
        val player = players[playerId] ?: return null
        val now = clock()
        val dt = ((now - player.updatedAt) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT)
        player.updatedAt = now
        player.yaw += turn * TURN_SPEED * dt
        val yaw = player.yaw
        player.x = (player.x + (sin(yaw) * forward + cos(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)
        player.z = (player.z + (-cos(yaw) * forward + sin(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)

        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    /**
     * Запоминает положение игрока, посчитанное его клиентом (коллизии и прыжок
     * живут в клиенте). Сервер только ограничивает координаты пределами мира.
     */
    @Transactional
    fun setPose(playerId: Long, x: Float, y: Float, z: Float, yaw: Float): WorldSnapshot? {
        val player = players[playerId] ?: return null
        player.updatedAt = clock()
        player.x = x.coerceIn(-LIMIT, LIMIT)
        player.y = y.coerceIn(-LIMIT, LIMIT)
        player.z = z.coerceIn(-LIMIT, LIMIT)
        player.yaw = yaw

        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    @Transactional
    fun leave(playerId: Long): Boolean {
        players.remove(playerId) != null
        return true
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
