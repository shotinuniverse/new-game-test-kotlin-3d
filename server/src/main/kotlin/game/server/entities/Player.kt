package game.server.entities

import game.shared.Durability
import game.shared.PlayerEquipment
import game.shared.Leveling
import java.time.Instant
import java.time.ZonedDateTime

data class Player(
    val id: Long = 0,
    val username: String,
    val passwordHash: String,
    val displayName: String,
    val email: String? = null,
    val createdAt: ZonedDateTime = ZonedDateTime.now(),
    var lastLogin: ZonedDateTime? = null,
    val gold: Int = 0,
    val xp: Int = 0,
    val learnedSkills: Int = 0,
    val pistolLoaded: Boolean = true,
    val attributes: PlayerAttributes = PlayerAttributes(),
    val skills: PlayerSkills = PlayerSkills(),
    val questStep: Int = 0,
    val bellQuest: Int = 0,
    val laboratory: Int = 0,
    val questCount: Int = 0,
    val wardrobe: Int = 0,
    val level: Int = 1,
    val hp: Int = Leveling.maxHp(1),
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val yaw: Float = 0f,
    val sessionToken: String? = null,
    val sessionExpiresAt: Instant? = null,
    val legWound: Float = 0f,
    val armWound: Float = 0f,
    val legBleed: Float = 0f,
    val armBleed: Float = 0f,
    val legBleedRate: Float = 0f,
    val armBleedRate: Float = 0f,
    val swordDurability: Int = Durability.MAX,
    val pistolDurability: Int = Durability.MAX,
    val equipment: PlayerEquipment = PlayerEquipment(),
    val cityX: Float? = null,
    val cityY: Float? = null,
    val cityZ: Float? = null,
    val cityYaw: Float? = null,
)
