package game.server

import game.server.auth.Accounts
import game.server.auth.AuthController
import game.server.auth.PasswordHash
import game.server.cache.InMemoryGameCache
import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.Player
import game.server.entities.PurchaseRequest
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import org.mockito.Mockito
import game.shared.GameApi
import game.shared.Session
import game.shared.GameProtocol
import game.shared.KeyValues
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicLong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * Вход через `/auth`: регистрация, пароли, гостевые аккаунты — и как выданный токен
 * открывает мир в `/game`. Токен лежит в строке игрока, поэтому один секрет работает
 * и для лаунчера, и для игровых команд.
 */
class AuthTest {
    private val nextPlayerId = AtomicLong()
    private val dbPlayers = java.util.concurrent.ConcurrentHashMap<Long, Player>()
    private var beforeRegistrationLookup: (String) -> Unit = {}
    private val cache = InMemoryGameCache()

    private val accounts = Accounts(playerRepo(), cache)
    private val world = GameWorld(
        playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(),
        Mockito.mock(WorldObjectRepository::class.java), cache = cache, accounts = accounts,
    )
    private val mvc = MockMvcBuilders.standaloneSetup(AuthController(accounts, world), GameController(GameService(world))).build()

    @Test
    fun `game and account routes accept the same password with spaces`() {
        val response = mvc.perform(gamePost(GameProtocol.registerRequest("alice", "two words", "Alice")))
            .andExpect(status().isOk).andReturn().response
        val login = KeyValues.decode(post(GameApi.LOGIN, "username=alice\npassword=two words\n", 200))
        assertEquals(response.getHeader(GameProtocol.SESSION_HEADER), login["token"])
        mvc.perform(gamePost(GameProtocol.loginRequest("alice", "two words")))
            .andExpect(status().isOk)
        mvc.perform(gamePost(GameProtocol.registerRequest("bad-name", "two words", "Bad")))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `both account routes reject invalid credentials without changing the password`() {
        val invalid = listOf("bad-name" to "secret", "valid_name" to "", "valid_name" to "a".repeat(65))
        for ((name, password) in invalid) {
            post(GameApi.REGISTER, "username=$name\npassword=$password\n", 400)
            mvc.perform(gamePost(GameProtocol.registerRequest(name, password, "Hero")))
                .andExpect(status().isBadRequest)
        }
        post(GameApi.REGISTER, "username=duplicate_keys\npassword=first\npassword=second\n", 400)
        mvc.perform(gamePost("REGISTER\nusername=duplicate_keys\npassword=first\npassword=second\n"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `expired token is rejected in account and game routes`() {
        val nanos = AtomicLong()
        world.setClockForTest(nanos::get, epochStart = 1_700_000_000_000)
        val session = accounts.register("expired", "secret")
        exchangeGame(GameProtocol.joinRequest(), session.token)
        nanos.set(java.time.Duration.ofHours(24).toNanos())
        assertFalse(world.locked { world.authorize(session.token, session.playerId) })
        mvc.perform(get(GameApi.ME).header("Authorization", GameApi.authorization(session.token)))
            .andExpect(status().isUnauthorized)
        mvc.perform(gamePost(GameProtocol.joinRequest()).header("Authorization", GameApi.authorization(session.token)))
            .andExpect(status().isUnauthorized)
        val renewed = accounts.login("expired", "secret")
        assertFalse(renewed.token == session.token)
    }

    @Test
    fun `a stalled registration does not hold up another account's login`() {
        val session = accounts.register("active_user", "secret")
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val seconds = java.util.concurrent.TimeUnit.SECONDS
        beforeRegistrationLookup = { name ->
            if (name == "blocked_user") {
                entered.countDown()
                check(release.await(10, seconds))
            }
        }
        java.util.concurrent.Executors.newFixedThreadPool(2).use { executor ->
            val registration = executor.submit<Session> { accounts.register("blocked_user", "secret") }
            try {
                assertTrue(entered.await(5, seconds))
                val login = executor.submit<Session> { accounts.login("active_user", "secret") }
                assertEquals(session, login.get(3, seconds))
            } finally {
                release.countDown()
            }
            registration.get(5, seconds)
        }
    }

    @Test
    fun `register creates an account whose token joins the world`() {
        val body = post(GameApi.REGISTER, "username=bob\npassword=secret1\n", 200)
        val values = KeyValues.decode(body)
        assertEquals("bob", values["username"])
        val playerId = values["playerId"]!!.toLong()
        val token = values["token"]!!

        // Токен из ответа открывает мир: снимок приходит от имени аккаунта
        val joined = GameProtocol.parseSnapshot(exchangeGame(GameProtocol.joinRequest(), token))
        assertEquals(playerId, joined.selfId)

        // Своя позиция принимается
        exchangeGame(GameProtocol.poseRequest(playerId, 1f, 0f, 0f, 0f), token)

        // Токен другого игрока не командует чужим именем
        val stranger = KeyValues.decode(post(GameApi.GUEST, "", 200))["token"]!!
        mvc.perform(
            gamePost(GameProtocol.poseRequest(playerId, 2f, 0f, 0f, 0f))
                .header("Authorization", GameApi.authorization(stranger)),
        ).andExpect(status().isUnauthorized)

        // Голый вход без секрета — это новый гость, а не аккаунт по одному id
        val bare = mvc.perform(
            gamePost(GameProtocol.joinRequest()),
        ).andExpect(status().isOk).andReturn().response.contentAsString
        assertTrue(GameProtocol.parseSnapshot(bare).selfId != playerId)
    }

    @Test
    fun `login accepts the right password only`() {
        post(GameApi.REGISTER, "username=carol\npassword=pass1234\n", 200)
        post(GameApi.LOGIN, "username=carol\npassword=wrong\n", 401)
        post(GameApi.LOGIN, "username=nobody\npassword=pass1234\n", 401)

        val body = post(GameApi.LOGIN, "username=carol\npassword=pass1234\n", 200)
        val token = KeyValues.decode(body)["token"]!!
        val me = mvc.perform(get(GameApi.ME).header("Authorization", GameApi.authorization(token)))
            .andExpect(status().isOk)
            .andReturn().response.contentAsString
        assertEquals("carol", KeyValues.decode(me)["username"])
    }

    @Test
    fun `register validates username password and duplicates`() {
        post(GameApi.REGISTER, "username=ab\npassword=pass1234\n", 400)
        post(GameApi.REGISTER, "username=good_name\npassword=abc\n", 400)
        post(GameApi.REGISTER, "username=good_name\npassword=pass1234\n", 200)
        post(GameApi.REGISTER, "username=good_name\npassword=other\n", 409)
        // Регистр логина не важен: BOB и bob — одно имя
        post(GameApi.REGISTER, "username=GOOD_NAME\npassword=other\n", 409)
    }

    @Test
    fun `guest account is created without password`() {
        val body = post(GameApi.GUEST, "", 200)
        assertEquals("Guest", KeyValues.decode(body)["username"])
    }

    @Test
    fun `logout revokes the token`() {
        val token = KeyValues.decode(post(GameApi.REGISTER, "username=dave\npassword=pass1234\n", 200))["token"]!!
        val playerId = GameProtocol.parseSnapshot(exchangeGame(GameProtocol.joinRequest(), token)).selfId
        mvc.perform(post(GameApi.LOGOUT).header("Authorization", GameApi.authorization(token)))
            .andExpect(status().isOk)
        mvc.perform(get(GameApi.ME).header("Authorization", GameApi.authorization(token)))
            .andExpect(status().isUnauthorized)
        assertFalse(world.locked { world.isJoined(playerId) })
        // Отозванный токен не открывает и мир
        mvc.perform(
            gamePost(GameProtocol.joinRequest())
                .header("Authorization", GameApi.authorization(token)),
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `me answers 401 for unknown token`() {
        mvc.perform(get(GameApi.ME).header("Authorization", GameApi.authorization("no-such-token")))
            .andExpect(status().isUnauthorized)
        mvc.perform(get(GameApi.ME)).andExpect(status().isUnauthorized)
    }

    @Test
    fun `session token is cached on login and removed on logout`() {
        val body = KeyValues.decode(post(GameApi.REGISTER, "username=cached\npassword=pass1234\n", 200))
        val token = body["token"]!!
        val playerId = body["playerId"]!!.toLong()
        assertEquals(playerId, cache.sessions[token]?.playerId)

        mvc.perform(post(GameApi.LOGOUT).header("Authorization", GameApi.authorization(token)))
            .andExpect(status().isOk)
        assertNull(cache.sessions[token])
    }

    @Test
    fun `the same token resumes the world after logout of another account`() {
        // Сессии независимы: выход одного аккаунта не рвёт сессию другого
        val first = KeyValues.decode(post(GameApi.REGISTER, "username=eve\npassword=pass1234\n", 200))
        val second = KeyValues.decode(post(GameApi.REGISTER, "username=frank\npassword=pass1234\n", 200))
        mvc.perform(post(GameApi.LOGOUT).header("Authorization", GameApi.authorization(first["token"]!!)))
            .andExpect(status().isOk)

        val joined = GameProtocol.parseSnapshot(
            exchangeGame(GameProtocol.joinRequest(), second["token"]!!),
        )
        assertEquals(second["playerId"]!!.toLong(), joined.selfId)
    }

    @Test
    fun `password hash verifies the right password only`() {
        val hash = PasswordHash.hash("s3cret!")
        assertTrue(PasswordHash.verify("s3cret!", hash))
        assertFalse(PasswordHash.verify("S3cret!", hash))
        assertFalse(PasswordHash.verify("s3cret!", ""))
        assertFalse(PasswordHash.verify("s3cret!", "plain"))
    }

    private fun post(path: String, body: String, expected: Int): String =
        mvc.perform(post(path).contentType(MediaType.TEXT_PLAIN).content(body))
            .andExpect(status().`is`(expected))
            .andReturn().response.contentAsString

    private fun gamePost(message: String) =
        post(GameProtocol.PATH).contentType(MediaType.TEXT_PLAIN).content(message)
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())

    private fun exchangeGame(message: String, token: String): String =
        mvc.perform(
            gamePost(message)
                .header("Authorization", GameApi.authorization(token)),
        )
            .andExpect(status().isOk)
            .andReturn().response.contentAsString

    // Заглушки вместо базы: игроки в карте теста, инвентарь пуст, лог движения никуда не пишется
    private fun playerRepo(): PlayerRepository = stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val player = args!![0] as Player
                val saved = if (player.id == 0L) player.copy(id = nextPlayerId.incrementAndGet()) else player
                dbPlayers[saved.id] = saved
                saved
            }
            "findById" -> java.util.Optional.ofNullable(dbPlayers[args!![0] as Long])
            "findSessionState" -> dbPlayers[args!![0] as Long]?.let(::playerSessionState)
            "findSessionByToken" -> dbPlayers.values.firstOrNull { it.sessionToken == args!![0] }?.let(::playerSessionState)
            "findBySessionToken" -> dbPlayers.values.find { it.sessionToken == args!![0] }
            "findByUsernameIgnoreCase" -> dbPlayers.values.find {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }
            "existsByUsernameIgnoreCase" -> {
                val name = args!![0] as String
                beforeRegistrationLookup(name)
                dbPlayers.values.any { it.username.equals(name, ignoreCase = true) }
            }
            "saveSession" -> {
                val id = args!![0] as Long
                dbPlayers[id] = dbPlayers.getValue(id).copy(
                    sessionToken = args[1] as String,
                    sessionExpiresAt = args[2] as java.time.Instant,
                    lastLogin = args[3] as java.time.ZonedDateTime,
                )
                1
            }
            "clearSession" -> {
                val row = dbPlayers.values.firstOrNull { it.sessionToken == args!![0] }
                if (row == null) 0 else {
                    dbPlayers[row.id] = row.copy(sessionToken = null, sessionExpiresAt = null)
                    1
                }
            }
            "savePosition", "updateWallet", "updateVitals", "updateWounds", "updateProgressValues",
            "updateQuestState", "saveOutfitPresets", "updateAttributes", "updateSkills", "saveEquipment" -> 1
            else -> error("$method is not stubbed")
        }
    }

    private fun movementLogRepo(): MovementLogRepository = stub(MovementLogRepository::class.java) { method, args ->
        when (method) {
            "save" -> args!![0]
            "deleteByCreatedAtBefore" -> 0
            else -> error("$method is not stubbed")
        }
    }

    private fun itemRepo(): ItemRepository = stub(ItemRepository::class.java) { method, args ->
        when (method) {
            "findAll" -> listOf(
                Item(id = 1, name = "Кожаный жилет", type = "leather_vest", price = 100),
                Item(id = 2, name = "Меч", type = "sword", price = 150),
                Item(id = 3, name = "Зелье здоровья", type = "potion", price = 50),
                Item(id = 4, name = "Кольцо", type = "ring", price = 200),
            )
            else -> error("$method is not stubbed")
        }
    }

    private fun inventoryRepo(): InventoryRepository = stub(InventoryRepository::class.java) { method, args ->
        when (method) {
            "save" -> args!![0] as Inventory
            "deleteById" -> Unit
            "updateWeaponState" -> 1
            "findByPlayerId" -> emptyList<Inventory>()
            else -> error("$method is not stubbed")
        }
    }

    private fun purchaseRepo(): PurchaseRequestRepository = stub(PurchaseRequestRepository::class.java) { method, args ->
        when (method) {
            "existsById" -> false
            "save" -> args!![0] as PurchaseRequest
            else -> error("$method is not stubbed")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>, answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> answer(method.name, args) } as T
}
