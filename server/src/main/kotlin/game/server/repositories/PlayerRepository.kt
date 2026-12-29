package game.server.repositories

import game.server.entities.Player
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Optional

interface PlayerRepository {
    fun save(player: Player): Player
    fun findById(id: Long): Optional<Player>
    fun findByUsernameIgnoreCase(username: String): Player?
    fun existsByUsernameIgnoreCase(username: String): Boolean
    fun findBySessionToken(sessionToken: String): Player?
    fun savePosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int
    fun saveSession(id: Long, token: String, expiresAt: Instant, lastLogin: ZonedDateTime): Int
    fun clearSession(token: String): Int
}
