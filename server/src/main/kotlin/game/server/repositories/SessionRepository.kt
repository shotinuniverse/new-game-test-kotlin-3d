package game.server.repositories

import game.server.entities.LoginSession
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.ZonedDateTime

@Repository
interface SessionRepository : JpaRepository<LoginSession, String> {
    /** Массово удаляет закончившиеся сессии; возвращает число удалённых строк. */
    @Modifying
    @Transactional
    fun deleteByExpiresAtBefore(expiresAt: ZonedDateTime): Int
}
