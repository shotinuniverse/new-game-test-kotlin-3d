package game.shared

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Клиент API против заглушки сервера: вход, сессии, манифест и скачивание. */
class GameApiTest {
    private data class Call(val path: String, val authorization: String?, val body: String)

    private val calls = CopyOnWriteArrayList<Call>()

    private val stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { http ->
        http.createContext("/") { exchange ->
            val body = exchange.requestBody.readAllBytes().toString(StandardCharsets.UTF_8)
            calls += Call(
                exchange.requestURI.path,
                exchange.requestHeaders.getFirst("Authorization"),
                body,
            )
            fun respond(code: Int, text: String) {
                val bytes = text.toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(code, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            when (exchange.requestURI.path) {
                GameApi.LOGIN -> respond(200, "token=tok\nusername=bob\nplayerId=7\n")
                GameApi.REGISTER -> respond(409, "Username is already taken")
                GameApi.GUEST -> respond(200, "token=g\nusername=Guest\nplayerId=9\n")
                GameApi.ME -> when (exchange.requestHeaders.getFirst("Authorization")) {
                    "Bearer good" -> respond(200, "token=good\nusername=bob\nplayerId=7\n")
                    else -> respond(401, "Unauthorized")
                }
                GameApi.LOGOUT -> respond(200, "OK")
                GameApi.PROTOCOL -> respond(200, GameProtocol.protocolBody())
                GameApi.MANIFEST ->
                    respond(200, "version=1.2\nfile=game-1.2.zip\nsha256=abc\nsize=3\nprotocol=1\nnote=first\nnote=second\n")
                GameApi.DOWNLOAD -> respond(200, "abc")
                else -> respond(404, "No such path")
            }
        }
        http.start()
    }

    private val api = GameApi(URI.create("http://127.0.0.1:${stub.address.port}"))

    @Test
    fun `login sends credentials and parses the session`() {
        val session = api.login("bob", "secret")
        assertEquals(Session("tok", "bob", 7), session)
        val call = calls.last()
        assertEquals(GameApi.LOGIN, call.path)
        assertEquals(KeyValues.encode(mapOf("username" to "bob", "password" to "secret")), call.body)
    }

    @Test
    fun `server refusal becomes an error with its reason`() {
        val error = assertFailsWith<ApiError> { api.register("bob", "secret") }
        assertEquals(409, error.status)
        assertEquals("Username is already taken", error.body)
    }

    @Test
    fun `guest session needs no credentials`() {
        assertEquals(Session("g", "Guest", 9), api.guest())
        assertEquals(GameApi.GUEST, calls.last().path)
    }

    @Test
    fun `me answers the account of a live token and null for a dead one`() {
        assertEquals(Session("good", "bob", 7), api.me("good"))
        assertNull(api.me("expired"))
    }

    @Test
    fun `logout sends the token`() {
        api.logout("tok")
        assertEquals(GameApi.LOGOUT, calls.last().path)
        assertEquals(GameApi.authorization("tok"), calls.last().authorization)
    }

    @Test
    fun `manifest is parsed with its notes`() {
        val manifest = api.manifest()
        assertEquals(UpdateManifest("1.2", "game-1.2.zip", "abc", 3, listOf("first", "second"), protocol = 1), manifest)
    }

    @Test
    fun `protocol version is read from the server`() {
        assertEquals(GameProtocol.VERSION, api.protocol())
        assertEquals(GameApi.PROTOCOL, calls.last().path)
    }

    @Test
    fun `download reports progress and gives the whole stream`() {
        val progress = mutableListOf<Long>()
        val text = api.download({ progress += it }) { input -> input.readBytes().decodeToString() }
        assertEquals("abc", text)
        // Прогресс доходит до полного размера: маленький ответ может прийти и одним куском
        assertEquals(3L, progress.last())
    }

    @Test
    fun `bearer token helpers`() {
        assertEquals("Bearer x", GameApi.authorization("x"))
        assertEquals("x", GameApi.bearerToken("Bearer x"))
        assertEquals("x", GameApi.bearerToken("bearer  x"))
        assertNull(GameApi.bearerToken(null))
        assertNull(GameApi.bearerToken("Basic x"))
    }

    @Test
    fun `key values round trip`() {
        val text = KeyValues.encode(mapOf("token" to "a=b", "note" to "line"))
        assertEquals(mapOf("token" to "a=b", "note" to "line"), KeyValues.decode(text))
        // Повторяющиеся ключи идут по порядку, пустые и без знака равенства пропускаются
        assertEquals(
            listOf("a" to "1", "a" to "2", "b" to ""),
            KeyValues.lines("a=1\na=2\nb=\ngarbage\n"),
        )
    }

    @Test
    fun `manifest round trip and unsafe names`() {
        val manifest = UpdateManifest("1.2", "game-1.2.zip", "abc", 3, listOf("одна", "две"), protocol = 1)
        assertEquals(manifest, UpdateManifest.parse(manifest.encode()))

        assertFailsWith<IllegalArgumentException> {
            UpdateManifest.parse("version=1\nfile=../evil.zip\nsha256=a\nsize=1\n")
        }
        assertFailsWith<IllegalArgumentException> {
            UpdateManifest.parse("file=game.zip\nsha256=a\nsize=1\n")
        }
        assertFailsWith<IllegalArgumentException> {
            UpdateManifest.parse("version=1\nfile=game.zip\nsha256=a\nsize=x\n")
        }
        assertTrue(UpdateManifest.SAFE_NAME.matches("1.0-20261206.220000"))
    }
}
