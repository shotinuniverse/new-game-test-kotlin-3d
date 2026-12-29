package game.server.repositories

import game.server.entities.Player
import java.time.Instant
import java.time.ZonedDateTime
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import org.springframework.stereotype.Repository

@Repository
interface PlayerRepository : JpaRepository<Player, Long> {
    @Transactional
    @Modifying
    @Query("update Player p set p.x = :x, p.y = :y, p.z = :z, p.yaw = :yaw where p.id = :id")
    fun savePosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int

    @Transactional
    @Modifying
    @Query("update Player p set p.cityX = :x, p.cityY = :y, p.cityZ = :z, p.cityYaw = :yaw where p.id = :id")
    fun saveCityPosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int

    // Логин нечувствителен к регистру: «Bob» и «bob» — один аккаунт
    fun findByUsernameIgnoreCase(username: String): Player?
    fun existsByUsernameIgnoreCase(username: String): Boolean

    // Токен сессии однозначно указывает на строку игрока: так мир узнаёт владельца запроса
    fun findBySessionToken(sessionToken: String): Player?

    @Transactional
    @Modifying
    @Query("update Player p set p.sessionToken = :token, p.sessionExpiresAt = :expiresAt, p.lastLogin = :lastLogin where p.id = :id")
    fun saveSession(id: Long, token: String, expiresAt: Instant, lastLogin: ZonedDateTime): Int

    @Transactional
    @Modifying
    @Query("update Player p set p.sessionToken = null, p.sessionExpiresAt = null where p.sessionToken = :token")
    fun clearSession(token: String): Int
}
