package game.server

import game.server.entities.Player
import game.server.repositories.*
import game.shared.CitySites
import game.shared.GameItems
import game.shared.SiteProfile
import java.time.Instant
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.PlatformTransactionManager

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = [
        "spring.datasource.url=jdbc:h2:mem:city_persistence;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "game.redis.enabled=false",
    ],
)
class CityPersistenceTest {
    @Autowired private lateinit var players: PlayerRepository
    @Autowired private lateinit var movements: MovementLogRepository
    @Autowired private lateinit var items: ItemRepository
    @Autowired private lateinit var inventory: InventoryRepository
    @Autowired private lateinit var purchases: PurchaseRequestRepository
    @Autowired private lateinit var objects: WorldObjectRepository
    @Autowired private lateinit var transactions: PlatformTransactionManager

    @Test fun `city position and progress persist in H2 separately from legacy coordinates`() {
        val previous = System.getProperty("game.world")
        val world = try {
            System.setProperty("game.world","city")
            GameWorld(players,movements,items,inventory,purchases,objects, transactionManager = transactions)
        } finally {
            if (previous == null) System.clearProperty("game.world") else System.setProperty("game.world",previous)
        }
        val row = players.saveAndFlush(Player(
            username = "city-persistence", passwordHash = "", displayName = "City",
            sessionToken = "city-test-token", sessionExpiresAt = Instant.now().plusSeconds(3600),
            gold = 100, x = 12f, z = 15f,
        ))
        val joined = world.join(row.id,row.sessionToken) as GameWorld.JoinResult.Ok
        assertEquals(SiteProfile.CITY,joined.snapshot.siteProfile)
        assertTrue(CitySites.nearMerchant(joined.snapshot.players.single().x,joined.snapshot.players.single().z))
        assertTrue(world.interact(row.id,GameItems.MERCHANT_ID) is GameWorld.Outcome.Ok)
        assertTrue(world.leave(row.id))
        world.flushPersistence()
        val saved = players.findById(row.id).orElseThrow()
        assertEquals(12f,saved.x)
        assertEquals(15f,saved.z)
        assertNotNull(saved.cityX)
        assertEquals(1,saved.questStep)
        val again = world.join(row.id,row.sessionToken) as GameWorld.JoinResult.Ok
        assertEquals(saved.cityX!!,again.snapshot.players.single().x)
        world.leave(row.id)
        world.flushPersistence()
    }
}
