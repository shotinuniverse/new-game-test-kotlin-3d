package game.server.entities

import jakarta.persistence.*
import java.time.ZonedDateTime
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "battles")
data class Battle(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(name = "attacker_id", nullable = false) val attackerId: Long,
    @Column(name = "defender_id", nullable = false) val defenderId: Long,
    @Column(name = "winner_id") val winnerId: Long? = null,
    @Column(nullable = false) val result: String,
    @Column(name = "damage_dealt") val damageDealt: Int = 0,
    @Column(name = "damage_taken") val damageTaken: Int = 0,
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", updatable = false) val createdAt: ZonedDateTime = ZonedDateTime.now(),
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attacker_id", insertable = false, updatable = false) val attacker: Player? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "defender_id", insertable = false, updatable = false) val defender: Player? = null
)
