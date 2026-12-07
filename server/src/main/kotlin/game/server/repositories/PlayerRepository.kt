package game.server.repositories

import game.server.entities.Player
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface PlayerRepository : JpaRepository<Player, Long> {
    // Логин нечувствителен к регистру: «Bob» и «bob» — один аккаунт
    fun findByUsernameIgnoreCase(username: String): Player?
    fun existsByUsernameIgnoreCase(username: String): Boolean

    // Токен сессии однозначно указывает на строку игрока: так мир узнаёт владельца запроса
    fun findBySessionToken(sessionToken: String): Player?
}
