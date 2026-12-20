package game.server.repositories

import game.server.entities.Player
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

    // Логин нечувствителен к регистру: «Bob» и «bob» — один аккаунт
    fun findByUsernameIgnoreCase(username: String): Player?
    fun existsByUsernameIgnoreCase(username: String): Boolean

    // Токен сессии однозначно указывает на строку игрока: так мир узнаёт владельца запроса
    fun findBySessionToken(sessionToken: String): Player?
}
