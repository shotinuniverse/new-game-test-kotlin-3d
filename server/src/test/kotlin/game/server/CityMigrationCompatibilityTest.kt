package game.server

import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.sql.DriverManager

class CityMigrationCompatibilityTest {
    @Test fun `city v22 upgrades without losing the saved position`() {
        val url="jdbc:h2:mem:city_v22_merge_${System.nanoTime()};MODE=MySQL;DB_CLOSE_DELAY=-1"
        val old=Flyway.configure().dataSource(url,"sa","").locations("classpath:db/migration")
            .target("21").load()
        old.migrate()
        DriverManager.getConnection(url,"sa","").use { c ->
            c.createStatement().use { s ->
                s.executeUpdate("INSERT INTO players (username,password_hash,display_name) VALUES ('city-old','hash','City')")
                for (column in listOf("city_x","city_y","city_z","city_yaw"))
                    s.execute("ALTER TABLE players ADD COLUMN $column REAL")
                s.executeUpdate("UPDATE players SET city_x=123.5,city_y=4,city_z=-42,city_yaw=1")
                s.executeUpdate(
                    """INSERT INTO "flyway_schema_history" ("installed_rank","version","description","type","script","checksum","installed_by","execution_time","success")
                       SELECT MAX("installed_rank")+1,'22','city position','SQL','V22__city_position.sql',312642944,'sa',0,TRUE FROM "flyway_schema_history""""
                )
            }
        }
        val current=Flyway.configure().dataSource(url,"sa","").locations("classpath:db/migration").load()
        CityMigrationCompatibility.migrate(current)
        CityMigrationCompatibility.migrate(current)
        DriverManager.getConnection(url,"sa","").use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT city_x,city_y,city_z,city_yaw FROM players WHERE username='city-old'").use { r ->
                    r.next()
                    assertEquals(123.5f,r.getFloat(1))
                    assertEquals(4f,r.getFloat(2))
                    assertEquals(-42f,r.getFloat(3))
                    assertEquals(1f,r.getFloat(4))
                }
                s.executeQuery("SELECT COUNT(*) FROM player_position").use { r -> r.next(); assertEquals(1,r.getInt(1)) }
            }
        }
    }
}
