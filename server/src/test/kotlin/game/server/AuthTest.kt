package game.server

import game.server.auth.Accounts
import game.server.auth.AuthController
import game.server.auth.PasswordHash
import game.server.auth.Sessions
import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.LoginSession
import game.server.entities.Player
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.SessionRepository
import game.shared.GameApi
import game.shared.GameProtocol
import game.shared.KeyValues
import java.lang.reflect.Proxy
import java.time.ZoneOffset
import java.time.ZonedDateTime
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
 * Вход через `/auth`: регистрация, пароли, гостевые аккаунты и то, как токен сессии
 * открывает мир в `/game`.
 */
class AuthTest {
    private val nextPlayerId = AtomicLong()
    private val dbPlayers = LinkedHashMap<Long, Player>()
    private val dbSessions = LinkedHashMap<String, LoginSession>()

    private val sessions = Sessions(sessionRepo())
    private val accounts = Accounts(playerRepo(), sessions)
    private val mvc = MockMvcBuilders.standaloneSetup(
        AuthController(accounts, sessions),
        GameController(GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo()), sessions),
    ).build()

    @Test
    fun `register creates an account whose token joins the world`() {
        val body = post(GameApi.REGISTER, "username=bob\npassword=secret1\n", 200)
        val values = KeyValues.decode(body)
        assertEquals("bob", values["username"])
        val playerId = values["playerId"]!!.toLong()
        val token = values["token"]!!

        val joined = GameProtocol.parseSnapshot(exchangeGame(GameProtocol.joinRequest(), token))
        assertEquals(playerId, joined.selfId)

        // Своя позиция принимается
        exchangeGame(GameProtocol.poseRequest(playerId, 1f, 0f, 0f, 0f), token)

        // Токен другого игрока не командует чужим именем
        val stranger = sessions.open(42L)
        mvc.perform(
            post(GameProtocol.PATH).contentType(MediaType.TEXT_PLAIN)
                .content(GameProtocol.poseRequest(playerId, 2f, 0f, 0f, 0f))
                .header("Authorization", GameApi.authorization(stranger)),
        ).andExpect(status().isForbidden)

        // Без токена вообще нельзя
        mvc.perform(post(GameProtocol.PATH).contentType(MediaType.TEXT_PLAIN).content("JOIN"))
            .andExpect(status().isUnauthorized)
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
        mvc.perform(post(GameApi.LOGOUT).header("Authorization", GameApi.authorization(token)))
            .andExpect(status().isOk)
        mvc.perform(get(GameApi.ME).header("Authorization", GameApi.authorization(token)))
            .andExpect(status().isUnauthorized)
        mvc.perform(
            post(GameProtocol.PATH).contentType(MediaType.TEXT_PLAIN).content("JOIN")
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
    fun `password hash verifies the right password only`() {
        val hash = PasswordHash.hash("s3cret!")
        assertTrue(PasswordHash.verify("s3cret!", hash))
        assertFalse(PasswordHash.verify("S3cret!", hash))
        assertFalse(PasswordHash.verify("s3cret!", ""))
        assertFalse(PasswordHash.verify("s3cret!", "plain"))
    }

    @Test
    fun `expired session stops working`() {
        val clocked = Sessions(sessionRepo())
        var now = ZonedDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)
        clocked.setClockForTest { now }
        val token = clocked.open(11L)
        assertEquals(11L, clocked.playerId(token))

        // Через срок сессия недействительна
        now = now.plusDays(31)
        assertNull(clocked.playerId(token))
    }

    private fun post(path: String, body: String, expected: Int): String =
        mvc.perform(post(path).contentType(MediaType.TEXT_PLAIN).content(body))
            .andExpect(status().`is`(expected))
            .andReturn().response.contentAsString

    private fun exchangeGame(message: String, token: String): String =
        mvc.perform(
            post(GameProtocol.PATH).contentType(MediaType.TEXT_PLAIN).content(message)
                .header("Authorization", GameApi.authorization(token)),
        )
            .andExpect(status().isOk)
            .andReturn().response.contentAsString

    // Заглушки вместо базы: игроки и сессии в картах теста
    private fun playerRepo(): PlayerRepository = stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val player = args!![0] as Player
                val saved = if (player.id == 0L) player.copy(id = nextPlayerId.incrementAndGet()) else player
                dbPlayers[saved.id] = saved
                saved
            }
            "findById" -> java.util.Optional.ofNullable(dbPlayers[args!![0] as Long])
            "findByUsernameIgnoreCase" -> dbPlayers.values.find {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }
            "existsByUsernameIgnoreCase" -> dbPlayers.values.any {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }
            else -> error("$method is not stubbed")
        }
    }

    private fun sessionRepo(): SessionRepository = stub(SessionRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val saved = args!![0] as LoginSession
                dbSessions[saved.tokenHash] = saved
                saved
            }
            "findById" -> java.util.Optional.ofNullable(dbSessions[args!![0] as String])
            "deleteById" -> {
                dbSessions.remove(args!![0] as String)
                Unit
            }
            "deleteByExpiresAtBefore" -> 0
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
                Item(id = 1, name = "Броня", type = "armor", price = 100),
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
            "findByPlayerId" -> emptyList<Inventory>()
            else -> error("$method is not stubbed")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>, answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> answer(method.name, args) } as T
}
