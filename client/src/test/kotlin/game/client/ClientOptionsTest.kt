package game.client

import com.sun.net.httpserver.HttpServer
import game.shared.GameProtocol
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientOptionsTest {
    @Test
    fun `url token and headless flags are parsed`() {
        assertEquals(Options(false, null, null), Options.parse(arrayOf()))
        assertEquals(Options(false, "http://x/game", null), Options.parse(arrayOf("http://x/game")))
        assertEquals(Options(false, null, "t"), Options.parse(arrayOf("--token", "t")))
        assertEquals(
            Options(true, "http://x", "t"),
            Options.parse(arrayOf("--connect", "http://x", "--token", "t")),
        )
    }

    @Test
    fun `bad arguments are rejected`() {
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--token")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("a", "b")) }
    }
}

/**
 * Подключение против заглушки сервера: токен лаунчера открывает аккаунт, без токена клиент
 * заводит гостя и помнит его сессию, а отказ возвращает в игру без сервера — с причиной.
 */
class ConnectionTest {
    private var guests = 0
    private val joins = mutableListOf<String>()
    private var refuseJoinsWith: String? = null

    private val stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { http ->
        http.createContext(GameProtocol.PATH) { exchange ->
            val body = exchange.requestBody.reader().readText()
            val authorization = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            if (body == "JOIN") joins += authorization
            val refused = body == "JOIN" && authorization == "Bearer ${refuseJoinsWith.orEmpty()}"
            // Токен «stale» сервер не знает; названный в refuseJoinsWith уже в игре
            val status = when {
                body == "JOIN" && authorization == "Bearer stale" -> 401
                refused -> 409
                else -> 200
            }
            val response = if (status == 200) GameProtocol.encodeSnapshot(game.shared.WorldSnapshot(5, listOf(game.shared.PlayerSnapshot(5, 0f, 0f, 0f, 0f)))) else "Refused"
            val bytes = response.toByteArray()
            exchange.responseHeaders.add(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.createContext("/auth/guest") { exchange ->
            guests++
            val bytes = "token=guest-$guests\nusername=Guest\nplayerId=5\n".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    private fun endpoint(): URI = URI.create("http://127.0.0.1:${stub.address.port}${GameProtocol.PATH}")

    private fun store() = Files.createTempFile("session", ".txt")

    @Test
    fun `launcher token signs every request and no guest is created`() {
        val store = store()
        val connection = connect(endpoint(), "launcher-token", store)!!

        assertEquals(5L, connection.link!!.selfId)
        assertEquals(null, connection.reason)
        assertEquals("Bearer launcher-token", joins.single())
        assertEquals(0, guests)
        connection.link!!.close()
    }

    @Test
    fun `invalid launcher token means offline play with the reason`() {
        val connection = connect(endpoint(), "stale", store())

        assertNull(connection.link)
        assertEquals("session is not valid, sign in again with the launcher", connection.reason)
        assertEquals(0, guests)
    }

    @Test
    fun `account already in the game means offline play with the reason`() {
        refuseJoinsWith = "launcher-token"
        val connection = connect(endpoint(), "launcher-token", store())

        assertNull(connection.link)
        assertEquals("this account is already in the game", connection.reason)
    }

    @Test
    fun `first run creates a guest session and remembers it`() {
        val store = store()
        val link = connect(endpoint(), null, store).link!!

        assertEquals(5L, link.selfId)
        assertEquals("guest-1", Files.readString(store).trim())
        assertEquals("Bearer guest-1", joins.single())
        link.close()
    }

    @Test
    fun `next run reuses the saved guest session`() {
        val store = store()
        connect(endpoint(), null, store).link!!.close()
        val guestsBefore = guests
        connect(endpoint(), null, store).link!!.close()

        // Гость не заводится заново: JOIN подписан прежним токеном
        assertEquals(guestsBefore, guests)
        assertEquals("Bearer guest-1", joins.last())
    }

    @Test
    fun `stale guest token is replaced with a fresh session`() {
        val store = store()
        Files.writeString(store, "stale")
        val link = connect(endpoint(), null, store).link!!

        assertEquals(5L, link.selfId)
        assertEquals("guest-1", Files.readString(store).trim())
        assertEquals(listOf("Bearer stale", "Bearer guest-1"), joins)
        link.close()
    }

    @Test
    fun `unreachable server means offline play`() {
        val connection = connect(URI.create("http://127.0.0.1:1${GameProtocol.PATH}"), null, store())

        assertNull(connection.link)
        assertTrue(connection.reason!!.startsWith("server is unavailable"))
    }
}
