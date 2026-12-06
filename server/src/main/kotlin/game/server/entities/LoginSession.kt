package game.server.entities

import jakarta.persistence.*
import java.time.ZonedDateTime

@Entity
@Table(name = "sessions")
data class LoginSession(
    // В базе лежит хэш токена: по украденной базе сессиями воспользоваться нельзя
    @Id @Column(name = "token_hash", length = 64) val tokenHash: String,
    @Column(name = "player_id", nullable = false) val playerId: Long,
    @Column(name = "expires_at", nullable = false) val expiresAt: ZonedDateTime,
)
