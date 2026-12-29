package game.server.repositories

import game.server.entities.Player
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Optional

data class SessionState(
    val playerId: Long,
    val sessionToken: String?,
    val sessionExpiresAt: Instant?,
    val lastLogin: ZonedDateTime?,
    val displayName: String,
    val passwordHash: String,
) {
    fun hasLiveSession(now: Instant): Boolean = sessionToken != null && sessionExpiresAt?.isAfter(now) == true
}

interface PlayerRepository {
    fun findSessionState(id: Long): SessionState?
    fun findSessionByToken(token: String): SessionState?
    fun save(player: Player): Player
    fun findById(id: Long): Optional<Player>
    fun saveCityPosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int
    fun findByUsernameIgnoreCase(username: String): Player?
    fun existsByUsernameIgnoreCase(username: String): Boolean
    fun findBySessionToken(sessionToken: String): Player?
    fun savePosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int
    fun saveSession(id: Long, token: String, expiresAt: Instant, lastLogin: ZonedDateTime): Int
    fun clearSession(token: String): Int
    fun updateWallet(id: Long, gold: Int): Int
    fun updateVitals(id: Long, hp: Int): Int
    fun updateWounds(
        id: Long, legWound: Float, armWound: Float, legBleed: Float, armBleed: Float,
        legBleedRate: Float, armBleedRate: Float,
    ): Int
    fun updateProgressValues(id: Long, xp: Int, level: Int): Int
    fun updateQuestState(id: Long, questStep: Int, questCount: Int, bellQuest: Int, laboratory: Int): Int
    fun saveOutfitPresets(playerId: Long, wardrobeCode: Int): Int
    fun saveEquipment(playerId: Long, equipment: game.shared.PlayerEquipment): Int
    fun updateAttributes(id: Long, attributes: game.server.entities.PlayerAttributes): Int
    fun updateSkills(id: Long, skills: game.server.entities.PlayerSkills): Int
}
