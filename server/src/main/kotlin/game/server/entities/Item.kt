package game.server.entities

import jakarta.persistence.*
import java.time.ZonedDateTime

@Entity
@Table(name = "items")
data class Item(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(nullable = false) val name: String,
    @Column(nullable = false) val type: String,
    @Column val description: String? = null,
    @Column(name = "stats_json", columnDefinition = "jsonb") val statsJson: String = "{}",
    @Column(nullable = false) val price: Int = 0,
    @Column(name = "created_at", updatable = false) val createdAt: ZonedDateTime = ZonedDateTime.now()
)
