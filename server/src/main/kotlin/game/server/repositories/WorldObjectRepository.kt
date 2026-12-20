package game.server.repositories

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

@Repository
class WorldObjectRepository(private val jdbc: JdbcTemplate) {
    fun isOpen(id: Long): Boolean = checkNotNull(
        jdbc.queryForObject("SELECT is_open FROM world_objects WHERE id = ?", Boolean::class.javaObjectType, id)
    )

    fun open(id: Long): Boolean =
        jdbc.update("UPDATE world_objects SET is_open = TRUE WHERE id = ? AND is_open = FALSE", id) == 1
}
