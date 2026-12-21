package game.server

import game.server.repositories.CreepState
import game.server.repositories.WorldObjectRepository
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

class CreepPersistenceTest {
    @Test fun corpseSurvivesReopeningAndStaleWritesCannotRestoreLoot() {
        val url = "jdbc:h2:mem:creeps-" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"
        fun jdbc() = JdbcTemplate(DriverManagerDataSource(url,"sa",""))
        val db = jdbc()
        val sql = javaClass.getResource("/db/migration/V16__creep_state.sql")!!.readText()
        db.execute(sql)
        val repository = WorldObjectRepository(db)
        val corpse = CreepState(1005,1,0,-23f,-6f,1f,System.currentTimeMillis()+20000,15,false)
        repository.saveCreep(corpse)
        assertEquals(corpse, WorldObjectRepository(jdbc()).creeps()!!.single())
        val looted = corpse.copy(revision=2,looted=true)
        repository.saveCreep(looted)
        repository.saveCreep(corpse)
        assertEquals(looted,WorldObjectRepository(jdbc()).creeps()!!.single())
    }
}
