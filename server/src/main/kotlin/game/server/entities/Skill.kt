package game.server.entities

import jakarta.persistence.*
import java.time.ZonedDateTime
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "skills")
data class Skill(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(unique = true, nullable = false) val name: String,
    @Column val description: String? = null,
    @Column(name = "damage_formula") val damageFormula: String? = null,
    @Column(name = "mana_cost") val manaCost: Int = 0,
    @Column val cooldown: Int = 0,
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", updatable = false) val createdAt: ZonedDateTime = ZonedDateTime.now()
)
