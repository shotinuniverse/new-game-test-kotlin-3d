package game.server.auth

import game.server.entities.LoginSession
import game.server.repositories.SessionRepository
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.ZonedDateTime

/** Сколько дней живёт сессия: всё это время лаунчер входит без пароля. */
const val SESSION_DAYS = 30L

/**
 * Сессии входа: токен → игрок. Токен — 32 случайных байта, известных только клиенту;
 * в базе лежит его хэш SHA-256.
 */
@Component
class Sessions(private val repo: SessionRepository) {
    private var now: () -> ZonedDateTime = ZonedDateTime::now
    private val random = SecureRandom()

    /** Открывает игроку новую сессию и возвращает её токен. */
    fun open(playerId: Long): String {
        val token = ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        repo.save(LoginSession(hash(token), playerId, now().plusDays(SESSION_DAYS)))
        // Просроченные сессии убираются заодно — отдельного расписания сервер не имеет
        repo.deleteByExpiresAtBefore(now())
        return token
    }

    /** Игрок, которому выдан токен; null, если токен неизвестен или сессия закончилась. */
    fun playerId(token: String?): Long? {
        if (token == null) return null
        val session = repo.findById(hash(token)).orElse(null) ?: return null
        return session.playerId.takeIf { session.expiresAt.isAfter(now()) }
    }

    fun revoke(token: String) = repo.deleteById(hash(token))

    internal fun setClockForTest(now: () -> ZonedDateTime) {
        this.now = now
    }

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
