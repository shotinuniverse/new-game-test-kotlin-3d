package game.server

import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.server.world.WeaponCatalog
import game.shared.GameItems
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.PlatformTransactionManager
import java.sql.DriverManager

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = ["game.redis.enabled=false", "spring.flyway.baseline-on-migrate=true"],
)
@EnabledIfEnvironmentVariable(named = "GAME_PG_TEST_URL", matches = ".+")
class PostgresWeaponMigrationTest {
    @Autowired private lateinit var jdbc: JdbcTemplate
    @Autowired private lateinit var playerRepo: PlayerRepository
    @Autowired private lateinit var inventoryRepo: InventoryRepository
    @Autowired private lateinit var itemRepo: ItemRepository
    @Autowired private lateinit var movementRepo: MovementLogRepository
    @Autowired private lateinit var purchaseRepo: PurchaseRequestRepository
    @Autowired private lateinit var objectRepo: WorldObjectRepository
    @Autowired private lateinit var weaponCatalog: WeaponCatalog
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun datasource(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { System.getenv("GAME_PG_TEST_URL") }
            registry.add("spring.datasource.username") { System.getenv("GAME_PG_TEST_USER") ?: "postgres" }
            registry.add("spring.datasource.password") { System.getenv("GAME_PG_TEST_PASSWORD") ?: "" }
            registry.add("spring.datasource.driver-class-name") { "org.postgresql.Driver" }
            registry.add("spring.flyway.locations") { "classpath:db/postgresql" }
            registry.add("spring.flyway.driver-class-name") { "org.postgresql.Driver" }
        }
    }

    @Test
    fun `clean postgres schema v23 and composite foreign keys reject foreign items in equipment slots`() {
        val version = jdbc.queryForObject("SELECT MAX(version::int) FROM flyway_schema_history WHERE success = TRUE AND version ~ '^[0-9]+$'", Int::class.java)
        assertEquals(23, version)
        assertEquals(5, weaponCatalog.all().size)

        val world = GameWorld(
            playerRepo, movementRepo, itemRepo, inventoryRepo, purchaseRepo, objectRepo,
            transactionManager = transactionManager, weaponCatalog = weaponCatalog,
        )
        val a = world.accounts.register("pg_user_a", "secret123")
        val b = world.accounts.register("pg_user_b", "secret123")
        assertTrue(world.join(a.playerId, a.token) is GameWorld.JoinResult.Ok)
        assertTrue(world.join(b.playerId, b.token) is GameWorld.JoinResult.Ok)

        val bPistol = jdbc.queryForObject("SELECT pistol_id FROM player_equipment WHERE player_id = ?", Long::class.java, b.playerId)!!
        // Составной FK (player_id, melee_id) -> inventory(player_id, id) не даёт сослаться на вещь игрока B.
        assertThrows(DataIntegrityViolationException::class.java) {
            jdbc.update("UPDATE player_equipment SET melee_id = ? WHERE player_id = ?", bPistol, a.playerId)
        }
        // Подделанная прямая ссылка вне слота (тестовый SELECT проверяет владельца отдельно) — серверная команда отказывает.
        assertTrue(world.equipItem(a.playerId, bPistol) is GameWorld.Outcome.Refused)
    }

    @Test
    fun `upgrade from v22 to v23 on real postgres copies durability charge and outfit flags`() {
        val hostUrl = System.getenv("GAME_PG_TEST_ADMIN_URL") ?: "jdbc:postgresql://127.0.0.1:55432/postgres"
        val user = System.getenv("GAME_PG_TEST_USER") ?: "postgres"
        val password = System.getenv("GAME_PG_TEST_PASSWORD") ?: ""
        val dbName = "pgup_${System.nanoTime()}"
        DriverManager.getConnection(hostUrl, user, password).use { conn ->
            conn.createStatement().execute("CREATE DATABASE $dbName")
        }
        try {
            val url = hostUrl.substringBeforeLast('/') + "/$dbName"
            val loc = "classpath:db/postgresql"
            Flyway.configure().dataSource(url, user, password).locations(loc).target("22").load().migrate()
            // Битовая маска: селектор ARMOR=1, снят HEAD в DAILY (shift 2 -> бит 2) и HANDS в STEALTH (shift 20 -> бит 25).
            val legacyCode = 1 or (1 shl 2) or (1 shl (20 + 6))
            DriverManager.getConnection(url, user, password).use { conn ->
                conn.createStatement().execute(
                    """INSERT INTO players (username, password_hash, display_name, sword_durability, pistol_durability, pistol_loaded, wardrobe, gold, hp)
                       VALUES ('legacy_pg', 'h', 'Legacy', 73, 61, FALSE, $legacyCode, 40, 80)"""
                )
            }
            Flyway.configure().dataSource(url, user, password).locations(loc).load().migrate()
            DriverManager.getConnection(url, user, password).use { conn ->
                conn.createStatement().executeQuery(
                    """SELECT pe.wardrobe, v.durability, pi.durability, pi.loaded
                       FROM player_equipment pe
                       JOIN inventory v ON v.id = pe.melee_id
                       JOIN inventory pi ON pi.id = pe.pistol_id"""
                ).use { rs ->
                    assertTrue(rs.next())
                    val wardrobe = rs.getInt(1)
                    assertEquals(0, wardrobe and 3)
                    assertEquals(1 shl 2, wardrobe and (1 shl 2))
                    assertEquals(1 shl (20 + 6), wardrobe and (1 shl (20 + 6)))
                    assertEquals(73, rs.getInt(2))
                    assertEquals(61, rs.getInt(3))
                    assertEquals(false, rs.getBoolean(4))
                    assertNotNull(wardrobe)
                }
                conn.createStatement().executeQuery("SELECT COUNT(*) FROM inventory").use { rs ->
                    rs.next()
                    assertEquals(2, rs.getInt(1))
                }
            }
        } finally {
            DriverManager.getConnection(hostUrl, user, password).use { conn ->
                conn.createStatement().execute("DROP DATABASE $dbName WITH (FORCE)")
            }
        }
    }
}
