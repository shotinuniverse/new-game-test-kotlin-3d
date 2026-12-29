package game.server.entities

import game.shared.Leveling
import game.shared.Durability
import jakarta.persistence.*
import java.time.Instant
import java.time.ZonedDateTime
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "players")
@SecondaryTable(name = "player_attributes")
@SecondaryTable(name = "player_skills")
@org.hibernate.annotations.SecondaryRow(table = "player_attributes", optional = false)
@org.hibernate.annotations.SecondaryRow(table = "player_skills", optional = false)
@org.hibernate.annotations.DynamicUpdate
data class Player(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(unique = true, nullable = false) val username: String,
    @Column(nullable = false) val passwordHash: String,
    @Column(name = "display_name", nullable = false) val displayName: String,
    @Column val email: String? = null,
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", updatable = false) val createdAt: ZonedDateTime = ZonedDateTime.now(),
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "last_login") var lastLogin: ZonedDateTime? = null,
    // Прогресс, пережидающий перезапуск сервера
    @Column(nullable = false) val gold: Int = 0,
    @Column(nullable = false) val xp: Int = 0,
    @Column(name = "learned_skills", nullable = false) val learnedSkills: Int = 0,
    @Column(name = "pistol_loaded", nullable = false) val pistolLoaded: Boolean = true,
    @Embedded val attributes: PlayerAttributes = PlayerAttributes(),
    @Embedded val skills: PlayerSkills = PlayerSkills(),
    @Column(name = "quest_step", nullable = false) val questStep: Int = 0,
    @Column(name = "bell_quest", nullable = false) val bellQuest: Int = 0,
    @Column(name = "laboratory", nullable = false) val laboratory: Int = 0,
    @Column(name = "quest_count", nullable = false) val questCount: Int = 0,
    @Column(nullable = false) val wardrobe: Int = 0,
    @Column(nullable = false) val level: Int = 1,
    @Column(nullable = false) val hp: Int = Leveling.maxHp(1),
    // Последнее положение: игрок входит там, где вышел
    @Column(nullable = false) val x: Float = 0f,
    @Column(nullable = false) val y: Float = 0f,
    @Column(nullable = false) val z: Float = 0f,
    @Column(nullable = false) val yaw: Float = 0f,
    // Секрет, без которого JOIN по id не доказывает, что это тот же игрок
    @Column(name = "session_token", length = 64) val sessionToken: String? = null,
    @Column(name = "session_expires_at") val sessionExpiresAt: Instant? = null,
    @Column(name = "leg_wound", nullable = false) val legWound: Float = 0f,
    @Column(name = "arm_wound", nullable = false) val armWound: Float = 0f,
    @Column(name = "leg_bleed", nullable = false) val legBleed: Float = 0f,
    @Column(name = "arm_bleed", nullable = false) val armBleed: Float = 0f,
    @Column(name = "leg_bleed_rate", nullable = false) val legBleedRate: Float = 0f,
    @Column(name = "arm_bleed_rate", nullable = false) val armBleedRate: Float = 0f,
    @Column(name = "sword_durability", nullable = false) val swordDurability: Int = Durability.MAX,
    @Column(name = "pistol_durability", nullable = false) val pistolDurability: Int = Durability.MAX,
    @Column(name = "city_x") val cityX: Float? = null,
    @Column(name = "city_y") val cityY: Float? = null,
    @Column(name = "city_z") val cityZ: Float? = null,
    @Column(name = "city_yaw") val cityYaw: Float? = null,
)
