package game.server.auth

import game.server.GameClock
import game.server.SystemGameClock
import game.server.cache.CachedSession
import game.server.cache.GameCache
import game.server.entities.Player
import game.server.repositories.PlayerRepository
import game.shared.Session
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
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
 * Аккаунты: правила входа, общие для всех адресов `/auth`.
 * Токен сессии хранится в players: им лаунчер входит, и им же клиент подписывает
 * игровые команды.
 */
@Component
class Accounts(
    private val players: PlayerRepository,
    private val cache: GameCache? = null,
    clock: GameClock = SystemGameClock,
) {
    /** Отказ с кодом ответа и причиной. */
    class Rejected(val status: Int, reason: String) : RuntimeException(reason)

    internal final var clock = clock
        private set
    private val registrationLocks = Array(64) { Any() }
    private val sessionLocks = Array(128) { Any() }

    private fun sessionLock(id: Long): Any = sessionLocks[Math.floorMod(id.hashCode(), sessionLocks.size)]

    internal fun setClockForTest(clock: GameClock) {
        this.clock = clock
    }

    private val usernameRule = Regex("[\\p{L}\\p{Nd}_]{3,20}")

    // Хэш несуществующего имени: время ответа не выдаёт, какие логины заняты
    private val unknownHash by lazy { PasswordHash.hash("no-such-account") }

    fun register(username: String, password: String, displayName: String = username.trim()): Session {
        val name = username.trim()
        if (!usernameRule.matches(name)) {
            throw Rejected(HttpStatus.BAD_REQUEST.value(), "Username must be 3-20 letters, digits or underscores")
        }
        requirePassword(password)
        val passwordHash = PasswordHash.hash(password)
        val foldedName = name.uppercase(java.util.Locale.ROOT)
        val player = synchronized(registrationLocks[Math.floorMod(foldedName.hashCode(), registrationLocks.size)]) {
            if (players.existsByUsernameIgnoreCase(name)) {
                throw Rejected(HttpStatus.CONFLICT.value(), "Username is already taken")
            }
            try {
                players.save(Player(
                    username = name,
                    passwordHash = passwordHash,
                    displayName = displayName.takeIf { it.isNotBlank() && it.length <= 64 } ?: name,
                    createdAt = clock.instant().atZone(ZoneOffset.UTC),
                    sessionToken = newSessionToken(),
                    sessionExpiresAt = newSessionExpiry(),
                ))
            } catch (_: DataIntegrityViolationException) {
                throw Rejected(HttpStatus.CONFLICT.value(), "Username is already taken")
            }
        }
        remember(player)
        return signedIn(player)
    }

    fun login(username: String, password: String): Session {
        requirePassword(password)
        val player = players.findByUsernameIgnoreCase(username.trim())
        val matches = PasswordHash.verify(password, player?.passwordHash ?: unknownHash)
        if (player == null || !matches) {
            throw Rejected(HttpStatus.UNAUTHORIZED.value(), "Invalid username or password")
        }
        return synchronized(sessionLock(player.id)) {
            val current = players.findSessionState(player.id)
            if (current == null || current.passwordHash != player.passwordHash) {
                throw Rejected(HttpStatus.UNAUTHORIZED.value(), "Invalid username or password")
            }
            val now = clock.instant()
            val valid = current.hasLiveSession(now)
            val token = if (valid) requireNotNull(current.sessionToken) else newSessionToken()
            val expiresAt = if (valid) requireNotNull(current.sessionExpiresAt) else newSessionExpiry(now)
            if (players.saveSession(current.playerId, token, expiresAt, now.atZone(ZoneOffset.UTC)) == 0) {
                throw Rejected(HttpStatus.UNAUTHORIZED.value(), "Invalid username or password")
            }
            val saved = player.copy(sessionToken = token, sessionExpiresAt = expiresAt)
            remember(saved)
            signedIn(saved)
        }
    }

    /** Гость без аккаунта: отдельный игрок, его прогресс ни с кем не связан. */
    fun guest(displayName: String = "Guest"): Session = signedIn(createGuest(displayName))

    internal fun createGuest(displayName: String): Player {
        val player = players.save(Player(
            username = "player_${UUID.randomUUID()}",
            passwordHash = "",
            displayName = displayName,
            createdAt = clock.instant().atZone(ZoneOffset.UTC),
            sessionToken = newSessionToken(),
            sessionExpiresAt = newSessionExpiry(),
        ))
        remember(player)
        return player
    }

    fun byToken(token: String): Session? = playerByToken(token)?.let(::signedIn)

    internal fun playerByToken(token: String): Player? {
        val cached = cache?.sessionByToken(token)
        val player = if (cached != null) players.findById(cached.playerId).orElse(null)
            else players.findBySessionToken(token)
        if (player?.sessionToken != token || !player.hasLiveSession(clock.instant())) {
            cache?.removeSession(token)
            return null
        }
        remember(player)
        return player
    }

    internal fun <T> withCurrentSession(id: Long, token: String, action: (Instant?) -> T): T =
        synchronized(sessionLock(id)) {
            val row = players.findSessionState(id)
            val expiresAt = row?.takeIf { it.sessionToken == token && it.hasLiveSession(clock.instant()) }?.sessionExpiresAt
            action(expiresAt)
        }

    fun revoke(token: String, onRevoked: () -> Unit = {}) {
        val owner = players.findSessionByToken(token)
        if (owner != null) synchronized(sessionLock(owner.playerId)) {
            if (players.clearSession(token) != 0) onRevoked()
        }
        cache?.removeSession(token)
    }

    private fun newSessionExpiry(now: Instant = clock.instant()): Instant = now.plus(Duration.ofHours(24))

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

internal fun Player.hasLiveSession(now: Instant): Boolean =
    sessionToken != null && sessionExpiresAt?.isAfter(now) == true
