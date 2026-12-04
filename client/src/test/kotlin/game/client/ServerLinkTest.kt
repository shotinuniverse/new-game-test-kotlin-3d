package game.client

import com.sun.net.httpserver.HttpServer
import game.shared.GameProtocol
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Поток синхронизации ServerLink против заглушки сервера: что и сколько раз клиент отправляет.
 */
class ServerLinkTest {
    private val requests = CopyOnWriteArrayList<String>()

    // Заглушка отвечает снимком с одним живым игроком, а на LEAVE — как настоящий сервер, «OK»
    private val stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { http ->
        http.createContext(GameProtocol.PATH) { exchange ->
            val body = exchange.requestBody.reader().readText()
            requests += body
            val response = if (body.startsWith("LEAVE")) "OK" else "1\n1 0.0000 0.0000 0.0000 0.0000 100 100 0 0 0 1"
            val bytes = response.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    @Test
    fun `state goes to the server once per change`() {
        val link = link()
        try {
            link.join()
            link.startSync()
            assertEquals(listOf("JOIN"), requests.toList())

            link.setState(90, 15, 25)
            await { "STATE 1 90 15 25" in requests }
            // Пока итог боя не менялся, повторов нет
            link.setState(90, 15, 25)
            Thread.sleep(300)
            assertEquals(listOf("JOIN", "STATE 1 90 15 25"), requests.toList())

            link.setState(0, 30, 50)
            await { "STATE 1 0 30 50" in requests }
            assertEquals(listOf("JOIN", "STATE 1 90 15 25", "STATE 1 0 30 50"), requests.toList())
        } finally {
            link.close()
            stub.stop(0)
        }
    }

    private fun link() = ServerLink(URI.create("http://127.0.0.1:${stub.address.port}${GameProtocol.PATH}"))

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(20)
        check(condition()) { "Stub server did not get the request in time" }
    }
}
