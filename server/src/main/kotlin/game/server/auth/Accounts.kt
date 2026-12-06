package game.server.auth

import game.server.entities.Player
import game.server.repositories.PlayerRepository
import game.shared.Session
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.time.ZonedDateTime
import java.util.UUID

/**
 * Аккаунты: правила входа, общие для всех адресов `/auth`. Прогресс игрока лежит
 * в строке `players`, поэтому новый логин всегда начинает с нуля, а старый продолжает.
 */
@Component
class Accounts(private val players: PlayerRepository, private val sessions: Sessions) {
    /** Отказ с кодом ответа и причиной. */
    class Rejected(val status: Int, reason: String) : RuntimeException(reason)

    private val usernameRule = Regex("[\\p{L}\\p{Nd}_]{3,20}")

    // Хэш несуществующего имени: время ответа не выдаёт, какие логины заняты
    private val unknownHash by lazy { PasswordHash.hash("no-such-account") }

    fun register(username: String, password: String): Session {
        val name = username.trim()
        if (!usernameRule.matches(name)) {
            throw Rejected(HttpStatus.BAD_REQUEST.value(), "Username must be 3-20 letters, digits or underscores")
        }
        requirePassword(password)
        if (players.existsByUsernameIgnoreCase(name)) {
            throw Rejected(HttpStatus.CONFLICT.value(), "Username is already taken")
        }
        val player = try {
            players.save(Player(username = name, passwordHash = PasswordHash.hash(password), displayName = name))
        } catch (taken: DataIntegrityViolationException) {
            // Два запроса о регистрации одного имени прошли проверку одновременно
            throw Rejected(HttpStatus.CONFLICT.value(), "Username is already taken")
        }
        return signedIn(player)
    }

    fun login(username: String, password: String): Session {
        val player = players.findByUsernameIgnoreCase(username.trim())
        val matches = PasswordHash.verify(password, player?.passwordHash ?: unknownHash)
        if (player == null || !matches) {
            throw Rejected(HttpStatus.UNAUTHORIZED.value(), "Invalid username or password")
        }
        players.save(player.copy(lastLogin = ZonedDateTime.now()))
        return signedIn(player)
    }

    /** Гость без аккаунта: отдельный игрок, его прогресс ни с кем не связан. */
    fun guest(): Session = signedIn(players.save(Player(
        username = "player_${UUID.randomUUID()}",
        passwordHash = "",
        displayName = "Guest",
    )))

    /** Владелец токена; null, если сессия неизвестна, истекла или отозвана. */
    fun byToken(token: String): Session? {
        val player = players.findById(sessions.playerId(token) ?: return null).orElse(null) ?: return null
        return Session(token, player.username, player.id)
    }

    private fun requirePassword(password: String) {
        if (password.length !in 4..64 || password.any { it == '\n' || it == '\r' }) {
            throw Rejected(HttpStatus.BAD_REQUEST.value(), "Password must be 4-64 characters on a single line")
        }
    }

    private fun signedIn(player: Player) = Session(sessions.open(player.id), player.displayName, player.id)
}
