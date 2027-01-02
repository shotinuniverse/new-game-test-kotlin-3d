package game.client

import com.sun.net.httpserver.HttpServer
import game.shared.GameProtocol
import game.shared.InventoryEntry
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.WorldSnapshot
import game.shared.StaminaRules
import game.shared.Terrain
import org.joml.Vector3f
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import game.shared.Outfit
import game.shared.Wardrobe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Поток синхронизации ServerLink против заглушки сервера: что и сколько раз клиент отправляет.
 */
class ServerLinkTest {
    private val requests = CopyOnWriteArrayList<String>()
    private var failSnapshots = 0
    private var failBuys = 0
    private var failInteracts = 0
    private var failLeaves = 0
    private val inventoryKeys = CopyOnWriteArrayList<String>()
    private val interactKeys = CopyOnWriteArrayList<String>()
    @Volatile private var dressStarted: CountDownLatch? = null
    @Volatile private var dressRelease: CountDownLatch? = null

    // Заглушка отвечает снимком с одним живым игроком, а на LEAVE — как настоящий сервер, «OK»
    private val stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { http ->
        http.createContext(GameProtocol.PATH) { exchange ->
            val body = exchange.requestBody.reader().readText()
            requests += body
            if (body.startsWith("USE ")) {
                inventoryKeys += exchange.requestHeaders.getFirst(GameProtocol.TRADE_KEY_HEADER).orEmpty()
                if (inventoryKeys.size == 1) {
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                    return@createContext
                }
            }
            if (body.startsWith("INTERACT ")) {
                interactKeys += exchange.requestHeaders.getFirst(GameProtocol.TRADE_KEY_HEADER).orEmpty()
                if (failInteracts > 0) {
                    failInteracts--
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                    return@createContext
                }
            }
            if (body.startsWith("LEAVE") && failLeaves > 0) {
                failLeaves--
                exchange.sendResponseHeaders(503, -1)
                exchange.close()
                return@createContext
            }
            if (body.startsWith("DRESS ")) {
                val started = dressStarted
                if (started != null) {
                    dressStarted = null
                    started.countDown()
                    dressRelease?.await(5, TimeUnit.SECONDS)
                }
            }
            if (body.startsWith("BUY") && failBuys > 0) {
                failBuys--
                val denied = "temporary".toByteArray()
                exchange.sendResponseHeaders(500, denied.size.toLong())
                exchange.responseBody.use { it.write(denied) }
                exchange.close()
                return@createContext
            }
            if (body.startsWith("SNAPSHOT") && failSnapshots > 0) {
                failSnapshots--
                exchange.sendResponseHeaders(400, -1)
                exchange.close()
                return@createContext
            }
            val response = when {
                body.startsWith("LEAVE") -> "OK"
                body.startsWith("BUY") -> GameProtocol.encodeSnapshot(WorldSnapshot(
                    1, listOf(PlayerSnapshot(1, 0f, 0f, 10f, 0f, hp = 90, gold = 100, xp = 25)),
                    inventory = listOf(InventoryEntry(7, 1)),
                ))
                body.startsWith("SNAPSHOT") -> GameProtocol.encodeSnapshot(WorldSnapshot(
                    1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f), PlayerSnapshot(2, 1f, 0f, 1f, 0f)),
                ))
                else -> GameProtocol.encodeSnapshot(WorldSnapshot(
                    1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f)),
                    shop = if (body.startsWith("JOIN")) listOf(ShopEntry(1, "armor", "Броня", 100)) else emptyList(),
                ))
            }
            val bytes = response.toByteArray()
            exchange.responseHeaders.add("X-Game-Session", "stub-token")
            exchange.responseHeaders.add(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    @Test
    fun `combat and chest commands follow the queued pose`() {
        try {
            link().use { link ->
                link.join()
                link.setPose(0f, 0f, 10f, 0f, 0)
                link.attack(respawnCount = 0)
                link.interact(1001, respawnCount = 0)
                link.startSync()
                await { "INTERACT 1 1001" in requests }
            }
            assertEquals(listOf("JOIN", "POSE 1 0.0000 0.0000 10.0000 0.0000 0",
                "ATTACK 1", "INTERACT 1 1001", "LEAVE 1"), writes())
        } finally {
            stub.stop(0)
        }
    }

    @Test
    fun `idle client sees another player without posting movement`() {
        try {
            link().use { link ->
                link.join()
                link.startSync()
                await { link.snapshot.players.any { it.id == 2L } }
            }
            assertEquals(listOf("JOIN", "LEAVE 1"), writes())
        } finally {
            stub.stop(0)
        }
    }

    @Test
    fun `a dropped session joins again without blocking the caller`() {
        failSnapshots = 1
        try {
            link().use { link ->
                link.join()
                link.startSync()
                await { requests.count { it.startsWith("JOIN") } >= 2 }
            }
        } finally {
            failSnapshots = 0
            stub.stop(0)
        }
    }

    @Test
    fun `purchase flushes pose and receives the new balance and inventory`() {
        try {
            link().use { link ->
                link.join()
                link.setPose(0f, 0f, 10f, 0f, 0)
                assertTrue(link.buy(1))
                assertEquals(100, link.snapshot.players.single().gold)
                assertEquals(7L, link.snapshot.inventory.single().invId)
            }
            assertEquals(
                listOf("JOIN", "POSE 1 0.0000 0.0000 10.0000 0.0000 0", "BUY 1 1", "LEAVE 1"),
                writes(),
            )
        } finally {
            stub.stop(0)
        }
    }

    @Test
    fun `a timed out interact is retried with the same key`() {
        failInteracts = 1
        try {
            link().use { link ->
                link.join()
                link.interact(1001, respawnCount = 0)
                link.startSync()
                await { interactKeys.size == 2 }
                assertTrue(interactKeys.first().isNotBlank())
                assertEquals(interactKeys.first(), interactKeys.last())
            }
        } finally {
            failInteracts = 0
            stub.stop(0)
        }
    }

    @Test
    fun `leave retries a persistence timeout and then succeeds`() {
        failLeaves = 1
        try {
            link().use { link ->
                link.join()
            }
            assertEquals(2, requests.count { it.startsWith("LEAVE") })
        } finally {
            failLeaves = 0
            stub.stop(0)
        }
    }

    @Test
    fun `a timed out inventory trade is retried with the same key`() {
        try {
            link().use { link ->
                link.join()
                assertTrue(link.offerInventoryTrade(GameProtocol.useRequest(1, 7), "Готово", "Отказ"))
                link.startSync()
                await { inventoryKeys.size == 2 }
                assertTrue(inventoryKeys.first().isNotBlank())
                assertEquals(inventoryKeys.first(), inventoryKeys.last())
            }
        } finally {
            stub.stop(0)
        }
    }

    @Test
    fun `a lost purchase response is retried with the same request`() {
        failBuys = 1
        try {
            link().use { link ->
                link.join()
                assertTrue(link.offerBuy(1, "Куплено", "Покупка не удалась"))
                link.startSync()
                await { requests.count { it.startsWith("BUY ") } >= 2 }
                val buys = requests.filter { it.startsWith("BUY ") }
                assertEquals(buys[0], buys[1])
                assertTrue(buys[0].matches(Regex("BUY 1 1 [0-9a-f]{32}")))
            }
        } finally {
            failBuys = 0
            stub.stop(0)
        }
    }

    @Test
    fun `wardrobe update in flight preserves newer choice and stops resending`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        dressStarted = started
        dressRelease = release
        try {
            link().use { link ->
                link.join()
                val first = Wardrobe().select(Outfit.DAILY).all(false)
                val second = Wardrobe().select(Outfit.STEALTH)
                link.dress(first)
                link.startSync()
                assertTrue(started.await(5, TimeUnit.SECONDS))
                link.dress(second)
                release.countDown()
                await { requests.count { it.startsWith("DRESS ") } >= 2 && link.pendingWardrobe == null }
                Thread.sleep(250)
                assertEquals(listOf("DRESS 1 ${first.code}", "DRESS 1 ${second.code}"),
                    requests.filter { it.startsWith("DRESS ") })
            }
        } finally {
            release.countDown()
            stub.stop(0)
        }
    }

    @Test
    fun `full action queue reports that action was not sent`() {
        try {
            link().use { link ->
                link.join()
                repeat(9) { link.attack(respawnCount = 0) }
                assertEquals("Сервер не успевает принять действие", link.pollNotice())
            }
        } finally {
            stub.stop(0)
        }
    }

    @Test
    fun `predicted dodge starts only when the queue accepts it`() {
        try {
            link().use { link ->
                link.join()
                repeat(8) { link.attack(respawnCount = 0) }
                val player = Player().apply {
                    position.set(0f, Terrain.walkingHeight(0f, 0f), 0f)
                    onGround = true
                }
                val position = Vector3f(player.position)
                fun dodge() = player.dodge(PlayerInput()) { forward, strafe ->
                    link.dodge(player.respawnCount, forward, strafe)
                }
                assertFalse(dodge())
                assertEquals("Сервер не успевает принять действие", link.pollNotice())
                assertEquals(StaminaRules.MAX, player.stamina)
                assertFalse(player.dodging)
                player.update(0.02f, PlayerInput(), emptyList())
                assertEquals(position, player.position)

                link.startSync()
                await { requests.count { it == "ATTACK 1" } == 8 }
                assertTrue(requests.none { it.startsWith("DODGE ") })
                assertTrue(dodge())
                assertTrue(player.dodging)
                assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, player.stamina)
                await { GameProtocol.dodgeRequest(1, 0, 0, 0) in requests }
            }
        } finally {
            stub.stop(0)
        }
    }

    @Test
    fun `crouch travels with the queued pose flags`() {
        try {
            link().use { link ->
                link.join()
                link.setPose(0f, 0f, 10f, 0f, 0, crouching = true)
                link.startSync()
                await { "POSE 1 0.0000 0.0000 10.0000 0.0000 0 CROUCH" in requests }
            }
            assertEquals(
                listOf("JOIN", "POSE 1 0.0000 0.0000 10.0000 0.0000 0 CROUCH", "LEAVE 1"),
                writes(),
            )
        } finally {
            stub.stop(0)
        }
    }

    private fun writes() = requests.filterNot { it.startsWith("SNAPSHOT ") }

    private fun link() = ServerLink(
        URI.create("http://127.0.0.1:${stub.address.port}${GameProtocol.PATH}"),
        token = "test-token",
    )

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(20)
        check(condition()) { "Stub server did not get the request in time" }
    }
}
