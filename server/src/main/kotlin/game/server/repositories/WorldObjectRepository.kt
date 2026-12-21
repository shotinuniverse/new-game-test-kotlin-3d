package game.server.repositories

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

@Repository
class WorldObjectRepository(private val jdbc: JdbcTemplate) {
    fun creeps(): List<CreepState>? = jdbc.query("SELECT * FROM creep_state", { r, _ ->
        CreepState(r.getLong("id"),r.getLong("revision"),r.getInt("hp"),r.getFloat("x"),
            r.getFloat("z"),r.getFloat("yaw"),r.getLong("respawn_at"),r.getInt("loot_gold"),r.getBoolean("looted"))
    })

    fun saveCreep(s: CreepState) {
        jdbc.update("INSERT INTO creep_state (id,revision,hp,x,z,yaw,respawn_at,loot_gold,looted) SELECT ?,?,?,?,?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM creep_state WHERE id=?)",
            s.id,s.revision,s.hp,s.x,s.z,s.yaw,s.respawnAt,s.lootGold,s.looted,s.id)
        jdbc.update("UPDATE creep_state SET revision=?,hp=?,x=?,z=?,yaw=?,respawn_at=?,loot_gold=?,looted=? WHERE id=? AND revision < ?",
            s.revision,s.hp,s.x,s.z,s.yaw,s.respawnAt,s.lootGold,s.looted,s.id,s.revision)
    }
    fun isOpen(id: Long): Boolean = checkNotNull(
        jdbc.queryForObject("SELECT is_open FROM world_objects WHERE id = ?", Boolean::class.javaObjectType, id)
    )

    fun open(id: Long): Boolean =
        jdbc.update("UPDATE world_objects SET is_open = TRUE WHERE id = ? AND is_open = FALSE", id) == 1
}
