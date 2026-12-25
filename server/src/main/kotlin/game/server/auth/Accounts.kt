package game.server.auth

import game.server.cache.CachedSession
import game.server.cache.GameCache
import game.server.entities.Player
import game.server.repositories.PlayerRepository
import game.shared.Session
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.time.ZonedDateTime
import java.util.HexFormat
import java.util.UUID

/**
 * Секрет сессии: 32 случайных байта. Он же лежит в колонке players.session_token,
 * поэтому по токену сервер находит игрока и в `/auth`, и в командах `/game`.
 */
internal fun newSessionToken(): String {
    val bytes = ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return HexFormat.of().formatHex(bytes)
}

/**
 * Аккаунты: правила входа, общие для всех адресов `/auth`. Прогресс игрока лежит
 * в строке `players`, поэтому новый логин всегда начинает с нуля, а старый продолжает.
 * Токен сессии хранится в той же строке: им лаунчер входит, и им же клиент подписывает
 * игровые команды.
 */
@Component
class Accounts(
    private val players: PlayerRepository,
    private val cache: GameCache? = null,
) {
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
            players.save(Player(
                username = name,
                passwordHash = PasswordHash.hash(password),
                displayName = name,
                sessionToken = newSessionToken(),
            ))
        } catch (taken: DataIntegrityViolationException) {
            // Два запроса о регистрации одного имени прошли проверку одновременно
            throw Rejected(HttpStatus.CONFLICT.value(), "Username is already taken")
        }
        remember(player)
        return signedIn(player)
    }

    fun login(username: String, password: String): Session {
        val player = players.findByUsernameIgnoreCase(username.trim())
        val matches = PasswordHash.verify(password, player?.passwordHash ?: unknownHash)
        if (player == null || !matches) {
            throw Rejected(HttpStatus.UNAUTHORIZED.value(), "Invalid username or password")
        }
        // Токен живёт в строке игрока: повторный вход не разрывает сохранённую сессию
        val token = player.sessionToken ?: newSessionToken()
        val saved = players.save(player.copy(sessionToken = token, lastLogin = ZonedDateTime.now()))
        remember(saved)
        return signedIn(saved)
    }

    /** Гость без аккаунта: отдельный игрок, его прогресс ни с кем не связан. */
    fun guest(): Session {
        val player = players.save(Player(
            username = "player_${UUID.randomUUID()}",
            passwordHash = "",
            displayName = "Guest",
            sessionToken = newSessionToken(),
        ))
        remember(player)
        return signedIn(player)
    }

    /** Владелец токена; null, если токен неизвестен или вышел из аккаунта. */
    fun byToken(token: String): Session? {
        cache?.sessionByToken(token)?.let {
            return Session(token, it.displayName, it.playerId)
        }
        return players.findBySessionToken(token)?.let { player ->
            remember(player)
            Session(token, player.displayName, player.id)
        }
    }

    /** Выход из аккаунта: токен перестаёт указывать на игрока. */
    fun revoke(token: String) {
        players.findBySessionToken(token)?.let {
            players.save(it.copy(sessionToken = null))
            cache?.removeSession(token)
        }
    }

    private fun remember(player: Player) {
        val token = player.sessionToken ?: return
        cache?.putSession(token, CachedSession(player.id, player.displayName))
    }

    private fun requirePassword(password: String) {
        if (password.length !in 4..64 || password.any { it == '\n' || it == '\r' }) {
            throw Rejected(HttpStatus.BAD_REQUEST.value(), "Password must be 4-64 characters on a single line")
        }
    }

    private fun signedIn(player: Player) = Session(player.sessionToken!!, player.displayName, player.id)
}
