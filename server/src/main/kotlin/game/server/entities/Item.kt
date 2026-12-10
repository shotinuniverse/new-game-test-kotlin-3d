package game.server.entities

import jakarta.persistence.*
import java.time.ZonedDateTime
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "items")
data class Item(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(nullable = false) val name: String,
    @Column(nullable = false) val type: String,
    @Column val description: String? = null,
    @Column(name = "stats_json", length = 1000) val statsJson: String = "{}",
    @Column(nullable = false) val price: Int = 0,
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", updatable = false) val createdAt: ZonedDateTime = ZonedDateTime.now()
)
