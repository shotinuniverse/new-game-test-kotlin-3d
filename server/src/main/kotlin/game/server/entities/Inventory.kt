package game.server.entities

import game.shared.Durability
import jakarta.persistence.*
import java.time.ZonedDateTime
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "inventory")
data class Inventory(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(name = "player_id", nullable = false) val playerId: Long,
    @Column(name = "item_id", nullable = false) val itemId: Long,
    @Column(nullable = false) val quantity: Int = 1,
    @Column val slot: Int? = null,
    @Column(nullable = false) val durability: Int = Durability.MAX,
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "obtained_at", updatable = false) val obtainedAt: ZonedDateTime = ZonedDateTime.now(),
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", insertable = false, updatable = false) val player: Player? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id", insertable = false, updatable = false) val item: Item? = null
)
