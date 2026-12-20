package game.launcher

import com.sun.net.httpserver.HttpServer
import game.shared.GameApi
import game.shared.GameProtocol
import java.net.InetSocketAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Сверка протокола перед запуском: расхождение блокирует, недоступный сервер — нет. */
class ProtocolCheckTest {
    @Test
    fun `matching protocol allows launch`() {
        ProtocolStub(GameProtocol.protocolBody()).use { stub ->
            assertEquals(ProtocolCheck.Match, checkProtocol(stub.api))
        }
    }

    @Test
    fun `different protocol blocks launch`() {
        ProtocolStub((GameProtocol.VERSION + 1).toString()).use { stub ->
            val check = checkProtocol(stub.api)
            assertTrue(check is ProtocolCheck.Mismatch)
            assertTrue(check.reason.contains("протоколе ${GameProtocol.VERSION + 1}"))
        }
    }

    @Test
    fun `server without protocol endpoint blocks launch`() {
        ProtocolStub("missing", status = 404).use { stub ->
            val check = checkProtocol(stub.api)
            assertTrue(check is ProtocolCheck.Mismatch)
            assertEquals("Сервер не сообщает версию протокола. Обновите сервер.", check.reason)
        }
    }

    @Test
    fun `unreadable protocol body blocks launch`() {
        ProtocolStub("not-a-version").use { stub ->
            assertTrue(checkProtocol(stub.api) is ProtocolCheck.Mismatch)
        }
    }

    @Test
    fun `unreachable server does not look like a protocol mismatch`() {
        GameApi(URI.create("http://127.0.0.1:1")).use { api ->
            assertEquals(ProtocolCheck.Unreachable, checkProtocol(api))
        }
    }

    @Test
    fun `installed manifest protocol wins over the running launcher version`() {
        val installed = GameProtocol.VERSION + 1
        assertEquals(installed, expectedLaunchProtocol(installed))
        assertEquals(GameProtocol.VERSION, expectedLaunchProtocol(null))
        ProtocolStub(installed.toString()).use { stub ->
            assertEquals(ProtocolCheck.Match, checkProtocol(stub.api, expectedLaunchProtocol(installed)))
            assertTrue(checkProtocol(stub.api, expectedLaunchProtocol(null)) is ProtocolCheck.Mismatch)
        }
    }
}

private class ProtocolStub(body: String, status: Int = 200) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { http ->
        http.createContext(GameApi.PROTOCOL) { exchange ->
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    val api = GameApi(URI.create("http://127.0.0.1:${server.address.port}"))

    override fun close() {
        api.close()
        server.stop(0)
    }
}
