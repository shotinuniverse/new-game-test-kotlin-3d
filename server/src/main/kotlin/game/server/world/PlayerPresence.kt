package game.server.world

import game.server.GameClock
import game.server.world.entities.SimPlayer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant

internal class PlayerPresence(
    private val currentClock: () -> GameClock,
    private val players: Map<Long, SimPlayer>,
) {
    private val clock get() = currentClock()

    private data class ActiveSession(val token: String, val expiresAt: Instant)
    private val sessionByPlayer = HashMap<Long, ActiveSession>()
    private val departedByPlayer = HashMap<Long, ActiveSession>()

    fun isJoined(playerId: Long): Boolean = players[playerId]?.let { sessionIsActive(it, clock.nanoTime()) } ?: false

    /** Пришедшая команда — признак, что игрок ещё на связи. Иначе тик снимет его до разбора. */
    fun noteActivity(token: String?, playerId: Long?) {
        if (playerId == null || !authorize(token, playerId)) return
        players[playerId]?.lastSeenAt = clock.nanoTime()
    }

    /** Команда подписана секретом сессии, которая сейчас держит этого игрока в мире. */
    fun authorize(token: String?, playerId: Long): Boolean {
        val expected = sessionByPlayer[playerId] ?: return false
        if (token == null) return false
        return expected.expiresAt.isAfter(clock.instant()) && sameSecret(expected.token, token)
    }

    /**
     * Команду от имени игрока, который в мире, присылает чужая сессия. Игрока, которого
     * в мире нет, это не касается: его команда дойдёт до правила игры и получит отказ
     * «неизвестный игрок» — по нему клиент понимает, что пора войти заново.
     */
    fun heldByOther(token: String?, playerId: Long): Boolean {
        val expected = sessionByPlayer[playerId] ?: return false
        return !expected.expiresAt.isAfter(clock.instant()) || !sameSecret(expected.token, token)
    }

    fun activePlayer(playerId: Long): SimPlayer? = players[playerId]?.also { it.lastSeenAt = clock.nanoTime() }

    fun sessionIsActive(player: SimPlayer, now: Long): Boolean =
        now - player.lastSeenAt < SESSION_TIMEOUT_NANOS &&
            sessionByPlayer[player.id]?.expiresAt?.isAfter(clock.instant()) == true

    fun sameSecret(stored: String?, presented: String?): Boolean {
        if (stored == null || presented == null) return false
        return MessageDigest.isEqual(
            stored.toByteArray(StandardCharsets.UTF_8),
            presented.toByteArray(StandardCharsets.UTF_8),
        )
    }

    fun attach(playerId: Long, token: String, expiresAt: Instant) {
        departedByPlayer.remove(playerId)
        sessionByPlayer[playerId] = ActiveSession(token, expiresAt)
    }

    fun depart(playerId: Long) {
        sessionByPlayer.remove(playerId)?.let { departedByPlayer[playerId] = it }
    }

    fun authorizeDeparted(token: String?, playerId: Long): Boolean {
        val expected = departedByPlayer[playerId] ?: return false
        if (token == null) return false
        return expected.expiresAt.isAfter(clock.instant()) && sameSecret(expected.token, token)
    }

    fun ownerOf(token: String): Long? =
        sessionByPlayer.entries.firstOrNull { it.value.token == token }?.key

    fun remove(playerId: Long) {
        sessionByPlayer.remove(playerId)
        departedByPlayer.remove(playerId)
    }

    fun clear() {
        sessionByPlayer.clear()
        departedByPlayer.clear()
    }
}
