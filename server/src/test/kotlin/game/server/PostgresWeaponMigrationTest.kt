package game.server

import game.server.auth.Accounts
import game.server.repositories.JdbcInventoryRepository
import game.server.repositories.JdbcItemRepository
import game.server.repositories.JdbcMovementLogRepository
import game.server.repositories.JdbcPlayerRepository
import game.server.repositories.JdbcPurchaseRequestRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.WorldObjectRepository
import game.server.world.WeaponCatalog
import game.shared.Outfit
import game.shared.Wardrobe
import game.shared.WearSlot
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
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
    @Autowired private lateinit var inventoryRepo: game.server.repositories.InventoryRepository
    @Autowired private lateinit var itemRepo: game.server.repositories.ItemRepository
    @Autowired private lateinit var movementRepo: game.server.repositories.MovementLogRepository
    @Autowired private lateinit var purchaseRepo: game.server.repositories.PurchaseRequestRepository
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
    fun `clean postgres schema v26 and composite foreign keys reject foreign items in equipment slots`() {
        val version = jdbc.queryForObject("SELECT MAX(version::int) FROM flyway_schema_history WHERE success = TRUE AND version ~ '^[0-9]+$'", Int::class.java)
        assertEquals(26, version)
        assertEquals(6, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'players'", Int::class.java))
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
        assertThrows(DataIntegrityViolationException::class.java) {
            jdbc.update("UPDATE player_equipment SET melee_id = ? WHERE player_id = ?", bPistol, a.playerId)
        }
        assertTrue(world.equipItem(a.playerId, bPistol) is GameWorld.Outcome.Refused)
    }

    @Test
    fun `postgres legacy v21 full player passes v21 to v26 and repository login load save reload`() {
        val adminUrl = System.getenv("GAME_PG_TEST_ADMIN_URL") ?: "jdbc:postgresql://127.0.0.1:55432/postgres"
        val user = System.getenv("GAME_PG_TEST_USER") ?: "postgres"
        val password = System.getenv("GAME_PG_TEST_PASSWORD") ?: ""
        val dbName = "pgup_${System.nanoTime()}"
        DriverManager.getConnection(adminUrl, user, password).use { it.createStatement().execute("CREATE DATABASE $dbName") }
        try {
            val url = adminUrl.substringBeforeLast('/') + "/$dbName"
            val loc = "classpath:db/postgresql"
            Flyway.configure().dataSource(url, user, password).locations(loc).target("21").load().migrate()
            val playerId = DriverManager.getConnection(url, user, password).use(::insertFullV21Player)
            Flyway.configure().dataSource(url, user, password).locations(loc).load().migrate()

            val ds = DriverManagerDataSource(url, user, password)
            val jt = JdbcTemplate(ds)
            assertEquals(6, jt.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'players'", Int::class.java))
            val repo1 = JdbcPlayerRepository(jt)
            val accounts = Accounts(repo1)
            val login = accounts.login(LEGACY_TEST_USERNAME, LEGACY_TEST_PASSWORD)
            val invRepo = JdbcInventoryRepository(jt)
            val knifeItemId = jt.queryForObject("SELECT id FROM items WHERE type = 'knife'", Long::class.java)!!
            val knifeRow = invRepo.save(game.server.entities.Inventory(playerId = playerId, itemId = knifeItemId, durability = 95))

            fun newWorld(repo: PlayerRepository) = GameWorld(
                repo, JdbcMovementLogRepository(jt), JdbcItemRepository(jt), invRepo, JdbcPurchaseRequestRepository(jt),
                WorldObjectRepository(jt), transactionManager = DataSourceTransactionManager(ds),
                accounts = Accounts(repo), weaponCatalog = WeaponCatalog(jt),
            )
            val world = newWorld(repo1)
            assertTrue(world.join(playerId, login.token) is GameWorld.JoinResult.Ok)
            val self0 = world.refresh(playerId)!!.players.single { it.id == playerId }
            assertEquals(73, self0.swordDurability)
            assertEquals(61, self0.pistolDurability)
            assertFalse(self0.pistolLoaded)
            assertEquals(Outfit.DAILY, self0.wardrobe.outfit)
            assertFalse(self0.wardrobe.wearing(WearSlot.HEAD))
            assertFalse(self0.wardrobe.select(Outfit.STEALTH).wearing(WearSlot.HANDS))

            assertTrue(world.equipItem(playerId, knifeRow.id) is GameWorld.Outcome.Ok)
            assertTrue(world.dress(playerId, Wardrobe(0).toggle(WearSlot.HANDS)) is GameWorld.Outcome.Ok)
            world.locked { world.leave(playerId) }
            world.flushPersistence()

            val repo2 = JdbcPlayerRepository(jt)
            val world2 = newWorld(repo2)
            assertTrue(world2.join(playerId, login.token) is GameWorld.JoinResult.Ok)
            assertEquals("H2", world2.refresh(playerId)!!.players.single { it.id == playerId }.meleeModelKey)
            assertEquals(knifeRow.id, world2.refresh(playerId)!!.equipment?.meleeId)
            assertFalse(world2.refresh(playerId)!!.players.single { it.id == playerId }.wardrobe.wearing(WearSlot.HANDS))
            val knifeDur = jt.queryForObject("SELECT durability FROM inventory WHERE id = ?", Int::class.java, knifeRow.id)
            assertEquals(95, knifeDur)
        } finally {
            DriverManager.getConnection(adminUrl, user, password).use { it.createStatement().execute("DROP DATABASE $dbName WITH (FORCE)") }
        }
    }
}
