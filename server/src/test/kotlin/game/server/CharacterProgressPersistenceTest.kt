package game.server

import game.server.auth.Accounts
import game.server.entities.Player
import game.server.entities.withProgress
import game.server.repositories.PlayerRepository
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.server.entities.toProgress
import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.CombatRules
import game.shared.Skill
import game.shared.SkillBook
import game.shared.WorldCollision
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertInstanceOf

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = ["spring.datasource.url=jdbc:h2:mem:character_progress_jpa;MODE=MySQL;DB_CLOSE_DELAY=-1"],
)
@Transactional
class CharacterProgressPersistenceTest {
    @Autowired private lateinit var players: PlayerRepository
    @Autowired private lateinit var accounts: Accounts
    @Autowired private lateinit var entityManager: EntityManager
    @Autowired private lateinit var movements: MovementLogRepository
    @Autowired private lateinit var items: ItemRepository
    @Autowired private lateinit var inventory: InventoryRepository
    @Autowired private lateinit var purchases: PurchaseRequestRepository
    @Autowired private lateinit var objects: WorldObjectRepository
    @Autowired private lateinit var transactions: PlatformTransactionManager
    @Autowired private lateinit var jdbc: JdbcTemplate

    @Test
    fun `migrated server database stores attributes skill practice and book use`() {
        val player = players.save(Player(username = "progress-test", passwordHash = "test", displayName = "Test"))
        val trained = player.toProgress()
            .raise(Attribute.STRENGTH, 1, 2)!!
            .practice(Skill.ONE_HANDED, CharacterProgress.COMBAT_XP)
            .read(SkillBook.LOCKS)!!
        players.saveAndFlush(player.withProgress(trained))
        entityManager.clear()

        val restored = players.findById(player.id).orElseThrow().toProgress()
        assertEquals(trained, restored)
        assertEquals(null, restored.read(SkillBook.LOCKS))
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `chest write failure rolls back the single reward and retries after logout`() {
        val world = newWorld()
        val first = joinAtChest(world, "chest-first")
        val second = joinAtChest(world, "chest-second")
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val winner = Executors.newFixedThreadPool(2).use { pool ->
            val scores = listOf(first, second).map { player ->
                pool.submit<Pair<Long, Int>> {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    val result = world.locked { world.interact(player.id, 1001L) }
                    player.id to assertInstanceOf(GameWorld.Outcome.Ok::class.java, result).snapshot.players.single { it.id == player.id }.gold
                }
            }
            check(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            scores.map { it.get(5, TimeUnit.SECONDS) }.single { it.second == CombatRules.CHEST_GOLD_REWARD }.first
        }
        world.locked { world.leave(winner) }
        jdbc.execute("ALTER TABLE world_objects ADD CONSTRAINT chest_cannot_open CHECK (NOT is_open)")
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) { world.flushPersistence() }
            assertEquals(false, objects.isOpen(1001L))
            assertEquals(0, players.findById(winner).orElseThrow().gold)
        } finally {
            jdbc.execute("ALTER TABLE world_objects DROP CONSTRAINT chest_cannot_open")
        }
        world.awaitPersistence(winner)
        val restored = newWorld()
        val original = listOf(first, second).single { it.id == winner }
        val joined = assertInstanceOf(GameWorld.JoinResult.Ok::class.java, restored.join(winner, original.sessionToken))
        assertEquals(true, joined.snapshot.chests.single().isOpen)
        val replay = assertInstanceOf(GameWorld.Outcome.Ok::class.java, restored.locked { restored.interact(winner, 1001L) })
        assertEquals(CombatRules.CHEST_GOLD_REWARD, replay.snapshot.players.single().gold)
        val loser = listOf(first, second).single { it.id != winner }
        assertEquals(0, players.findById(loser.id).orElseThrow().gold)
        jdbc.update("UPDATE world_objects SET is_open = FALSE WHERE id = ?", 1001L)
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `player write failure rolls back the chest update`() {
        val world = newWorld()
        val player = joinAtChest(world, "chest-rejected")
        world.locked { assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.interact(player.id, 1001L)) }
        jdbc.execute("ALTER TABLE players ADD CONSTRAINT chest_reward_rejected CHECK (id <> ${player.id} OR gold = 0)")
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) { world.flushPersistence() }
            assertEquals(false, objects.isOpen(1001L))
            assertEquals(0, players.findById(player.id).orElseThrow().gold)
        } finally {
            jdbc.execute("ALTER TABLE players DROP CONSTRAINT chest_reward_rejected")
        }
        try {
            world.awaitPersistence(player.id)
            assertEquals(true, objects.isOpen(1001L))
            assertEquals(CombatRules.CHEST_GOLD_REWARD, players.findById(player.id).orElseThrow().gold)
        } finally {
            jdbc.update("UPDATE world_objects SET is_open = FALSE WHERE id = ?", 1001L)
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `a login racing a stale progress write preserves both changes`() {
        val original = accounts.register("progress_race", "secret")
        val loaded = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        Executors.newSingleThreadExecutor().use { writer ->
            val save = writer.submit {
                TransactionTemplate(transactions).executeWithoutResult {
                    val stale = players.findById(original.playerId).orElseThrow()
                    loaded.countDown()
                    check(proceed.await(10, TimeUnit.SECONDS))
                    players.save(stale.copy(gold = 123))
                }
            }
            try {
                org.junit.jupiter.api.Assertions.assertTrue(loaded.await(5, TimeUnit.SECONDS))
                accounts.revoke(original.token)
                val renewed = accounts.login("progress_race", "secret")
                proceed.countDown()
                save.get(10, TimeUnit.SECONDS)
                val stored = players.findById(original.playerId).orElseThrow()
                assertEquals(123, stored.gold)
                assertEquals(renewed.token, stored.sessionToken)
                assertEquals(renewed, accounts.byToken(renewed.token))
                assertEquals(null, accounts.byToken(original.token))
            } finally {
                proceed.countDown()
            }
        }
    }

    private fun newWorld() = GameWorld(
        players, movements, items, inventory, purchases, objects, transactionManager = transactions,
    )

    private fun joinAtChest(world: GameWorld, name: String): Player {
        val chest = WorldCollision.CHEST
        val player = players.saveAndFlush(Player(
            username = name, passwordHash = "", displayName = name, sessionToken = name,
            sessionExpiresAt = java.time.Instant.now().plusSeconds(3600),
            x = chest.x, y = chest.y, z = chest.z + 1f,
        ))
        assertInstanceOf(GameWorld.JoinResult.Ok::class.java, world.join(player.id, player.sessionToken))
        return player
    }
}
