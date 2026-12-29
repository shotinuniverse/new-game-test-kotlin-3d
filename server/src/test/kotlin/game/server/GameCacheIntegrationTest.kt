package game.server

import game.server.auth.Accounts
import game.server.cache.CachedShopItem
import game.server.cache.InMemoryGameCache
import game.server.entities.Item
import game.server.entities.Player
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.InventoryRepository
import game.server.repositories.WorldObjectRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicLong

class GameCacheIntegrationTest {
    @Test
    fun `accounts store sessions in cache and revoke removes them`() {
        val players = LinkedHashMap<Long, Player>()
        val nextId = AtomicLong()
        val cache = InMemoryGameCache()
        val accounts = Accounts(stub(PlayerRepository::class.java) { method, args ->
            when (method) {
                "save" -> {
                    val player = args!![0] as Player
                    val saved = if (player.id == 0L) player.copy(id = nextId.incrementAndGet()) else player
                    players[saved.id] = saved
                    saved
                }
                "findById" -> java.util.Optional.ofNullable(players[args!![0] as Long])
                "findSessionState" -> players[args!![0] as Long]?.let(::playerSessionState)
                "findSessionByToken" -> players.values.firstOrNull { it.sessionToken == args!![0] }?.let(::playerSessionState)
                "clearSession" -> {
                    val row = players.values.firstOrNull { it.sessionToken == args!![0] }
                    if (row == null) 0 else {
                        players[row.id] = row.copy(sessionToken = null, sessionExpiresAt = null)
                        1
                    }
                }
                "findBySessionToken" -> players.values.find { it.sessionToken == args!![0] }
                "findByUsernameIgnoreCase" -> players.values.find {
                    it.username.equals(args!![0] as String, ignoreCase = true)
                }
                "existsByUsernameIgnoreCase" -> players.values.any {
                    it.username.equals(args!![0] as String, ignoreCase = true)
                }
                else -> error("$method is not stubbed")
            }
        }, cache)

        val registered = accounts.register("bob", "pass1234")
        assertEquals(registered.playerId, cache.sessions[registered.token]?.playerId)

        // Устаревшая запись кэша не подтверждает сессию.
        players.clear()
        assertNull(accounts.byToken(registered.token))

        val second = accounts.register("carol", "pass1234")
        accounts.revoke(second.token)
        assertNull(cache.sessions[second.token])
        assertNull(accounts.byToken(second.token))

        val guest = accounts.guest()
        assertTrue(cache.sessions.containsKey(guest.token))
    }

    @Test
    fun `game world reads and stores shop catalog through cache`() {
        val dataSource = DriverManagerDataSource("jdbc:h2:mem:cache-shop-${System.nanoTime()};DB_CLOSE_DELAY=-1", "sa", "")
        val jdbc = JdbcTemplate(dataSource)
        jdbc.execute("CREATE TABLE world_objects (id BIGINT PRIMARY KEY, is_open BOOLEAN)")
        jdbc.update("INSERT INTO world_objects VALUES (1001, FALSE)")
        jdbc.execute(
            "CREATE TABLE creep_state (id BIGINT, revision BIGINT, hp INT, x FLOAT, z FLOAT, yaw FLOAT, " +
                "respawn_at BIGINT, loot_gold INT, looted BOOLEAN)",
        )
        val objects = WorldObjectRepository(jdbc)
        val cache = InMemoryGameCache()
        var itemReads = 0
        val itemRepo = stub(ItemRepository::class.java) { method, _ ->
            when (method) {
                "findAll" -> {
                    itemReads++
                    listOf(Item(id = 1, name = "Меч", type = "sword", price = 150))
                }
                else -> error("$method is not stubbed")
            }
        }
        val first = GameWorld(
            stub(PlayerRepository::class.java) { _, _ -> null },
            stub(MovementLogRepository::class.java) { _, _ -> null },
            itemRepo,
            stub(InventoryRepository::class.java) { _, _ -> null },
            stub(PurchaseRequestRepository::class.java) { _, _ -> null },
            objects,
            cache = cache,
        )
        first.preloadPersistent()
        assertEquals(1, itemReads)
        assertEquals(listOf(CachedShopItem(1, "sword", "Меч", 150)), cache.catalog)

        val failingItems = stub(ItemRepository::class.java) { method, _ ->
            error("catalog must come from cache, not $method")
        }
        val second = GameWorld(
            stub(PlayerRepository::class.java) { _, _ -> null },
            stub(MovementLogRepository::class.java) { _, _ -> null },
            failingItems,
            stub(InventoryRepository::class.java) { _, _ -> null },
            stub(PurchaseRequestRepository::class.java) { _, _ -> null },
            objects,
            cache = cache,
        )
        second.preloadPersistent()
    }

    @Test
    fun `concurrent catalog warmups share one repository read`() {
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val started = java.util.concurrent.CountDownLatch(1)
        val seconds = java.util.concurrent.TimeUnit.SECONDS
        val catalog = game.server.world.ShopCatalog(stub(ItemRepository::class.java) { method, _ ->
            check(method == "findAll")
            reads.incrementAndGet()
            entered.countDown()
            check(release.await(5, seconds))
            listOf(Item(id = 1, name = "Меч", type = "sword", price = 150))
        }, null)
        java.util.concurrent.Executors.newFixedThreadPool(2).use { workers ->
            val first = workers.submit<List<game.server.world.entities.SimShopItem>> { catalog.shopItems() }
            try {
                assertTrue(entered.await(5, seconds))
                val second = workers.submit<List<game.server.world.entities.SimShopItem>> {
                    started.countDown()
                    catalog.shopItems()
                }
                assertTrue(started.await(5, seconds))
                release.countDown()
                assertTrue(first.get(5, seconds) === second.get(5, seconds))
                assertEquals(1, reads.get())
            } finally {
                release.countDown()
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>, answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            answer(method.name, args)
        } as T
}
