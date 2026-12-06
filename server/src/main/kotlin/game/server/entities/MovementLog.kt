package game.server.entities

import jakarta.persistence.*
import java.time.ZonedDateTime
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "movement_logs")
data class MovementLog(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(name = "player_id", nullable = false) val playerId: Long,
    @Column(nullable = false) val x: Float,
    @Column(nullable = false) val y: Float,
    @Column(nullable = false) val z: Float,
    @Column val yaw: Float = 0f,
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", updatable = false) val createdAt: ZonedDateTime = ZonedDateTime.now(),
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", insertable = false, updatable = false) val player: Player? = null
)
