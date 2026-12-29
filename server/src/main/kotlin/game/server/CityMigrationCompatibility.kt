package game.server

import org.flywaydb.core.Flyway
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.sql.Connection

/**
 * The city branch previously used V22 for four position columns. Main uses V22 for
 * component tables. Keep the position columns and let Flyway run main's migrations.
 */
@Configuration
class CityMigrationCompatibility {
    @Bean
    fun cityCompatibleFlyway(): FlywayMigrationStrategy = FlywayMigrationStrategy { flyway ->
        migrate(flyway)
    }

    companion object {
        private const val CITY_V22_CHECKSUM = 312642944

        internal fun migrate(flyway: Flyway) {
            flyway.configuration.dataSource.connection.use { connection ->
                fun hasTable(name: String): Boolean =
                    connection.metaData.getTables(null,null,"%",arrayOf("TABLE")).use { rows ->
                        var found=false
                        while (rows.next()) if (rows.getString("TABLE_NAME").equals(name,true)) found=true
                        found
                    }
                if (hasTable("flyway_schema_history")) normalizeCityHistory(connection,::hasTable)
            }
            flyway.migrate()
        }

        private fun normalizeCityHistory(connection: Connection, hasTable: (String) -> Boolean) {
            val legacy = connection.prepareStatement(
                """SELECT "installed_rank", "script", "checksum", "success" FROM "flyway_schema_history" WHERE "version" = '22'"""
            ).use { statement ->
                statement.executeQuery().use { rows ->
                    if (!rows.next()) null else {
                        val rank=rows.getInt(1)
                        if (rows.getString(2)!="V22__city_position.sql" ||
                            rows.getInt(3)!=CITY_V22_CHECKSUM || !rows.getBoolean(4)) null else rank
                    }
                }
            } ?: return
            check(!hasTable("player_session") && !hasTable("player_position")) {
                "Legacy city V22 has unexpected component tables; restore a backup before migrating"
            }
            connection.prepareStatement("""SELECT COUNT(*) FROM "flyway_schema_history" WHERE "installed_rank" > ?""")
                .use { statement ->
                    statement.setInt(1,legacy)
                    statement.executeQuery().use { rows ->
                        rows.next()
                        check(rows.getInt(1)==0) { "Legacy city V22 has later migrations; manual migration is required" }
                    }
                }
            // Only the known obsolete history entry is removed. Player data and city columns remain.
            connection.prepareStatement(
                """DELETE FROM "flyway_schema_history" WHERE "installed_rank" = ? AND "version" = '22' AND "script" = 'V22__city_position.sql' AND "checksum" = ? AND "success" = TRUE"""
            ).use { statement ->
                statement.setInt(1,legacy)
                statement.setInt(2,CITY_V22_CHECKSUM)
                check(statement.executeUpdate()==1)
            }
        }
    }
}
