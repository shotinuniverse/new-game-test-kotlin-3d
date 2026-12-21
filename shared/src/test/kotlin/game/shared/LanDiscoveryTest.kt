package game.shared

import java.net.DatagramSocket
import java.net.DatagramPacket
import java.net.InetAddress
import kotlin.test.*

class LanDiscoveryTest {
    @Test fun repliesOnlyToDiscoveryAndReportsPort() {
        DatagramSocket(0, InetAddress.getLoopbackAddress()).use { server ->
            val thread = Thread { LanDiscovery.serve(server, 8123) }.apply { isDaemon = true; start() }
            DatagramSocket().use { client ->
                client.soTimeout = 1000
                val request = "KOTLIN_GAME_FIND_1".toByteArray()
                client.send(DatagramPacket(request, request.size, InetAddress.getLoopbackAddress(), server.localPort))
                val reply = DatagramPacket(ByteArray(128), 128)
                client.receive(reply)
                assertEquals("KOTLIN_GAME_SERVER_1 " + GameProtocol.VERSION + " 8123", String(reply.data,0,reply.length))
                val invalid = "invalid".toByteArray()
                client.send(DatagramPacket(invalid, invalid.size, InetAddress.getLoopbackAddress(), server.localPort))
                assertFailsWith<java.net.SocketTimeoutException> { client.receive(reply) }
            }
            server.close()
            thread.join(1000)
            assertFalse(thread.isAlive)
        }
    }
}
