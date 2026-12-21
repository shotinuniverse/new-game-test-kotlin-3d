package game.shared

import java.net.*
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration

/** Small, versioned LAN announcements contain no player or session information. */
object LanDiscovery {
    const val PORT = 18080
    private val query = "KOTLIN_GAME_FIND_1".toByteArray(UTF_8)

    fun serve(socket: DatagramSocket, httpPort: Int) {
        val reply = ("KOTLIN_GAME_SERVER_1 " + GameProtocol.VERSION + " " + httpPort).toByteArray(UTF_8)
        while (!socket.isClosed) {
            try {
                val packet = DatagramPacket(ByteArray(128), 128)
                socket.receive(packet)
                if (packet.data.copyOfRange(0, packet.length).contentEquals(query))
                    socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
            } catch (_: SocketException) { break }
            catch (_: java.io.IOException) { }
        }
    }

    fun find(timeout: Duration = Duration.ofSeconds(2)): List<String> {
        val found = sortedSetOf<String>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = 200
            val targets = mutableSetOf(InetAddress.getLoopbackAddress(), InetAddress.getByName("255.255.255.255"))
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp }.forEach { network ->
                network.interfaceAddresses.mapNotNullTo(targets) { it.broadcast }
            }
            targets.forEach { address -> runCatching { socket.send(DatagramPacket(query, query.size, address, PORT)) } }
            val until = System.nanoTime() + timeout.toNanos()
            while (System.nanoTime() < until) {
                try {
                    val packet = DatagramPacket(ByteArray(128), 128)
                    socket.receive(packet)
                    val parts = String(packet.data, 0, packet.length, UTF_8).split(' ')
                    val port = parts.getOrNull(2)?.toIntOrNull()
                    if (parts.size == 3 && parts[0] == "KOTLIN_GAME_SERVER_1" &&
                        parts[1] == GameProtocol.VERSION.toString() && port != null && port in 1..65535 &&
                        packet.address is Inet4Address) found += packet.address.hostAddress + ":" + port
                } catch (_: SocketTimeoutException) { }
            }
        }
        return found.toList()
    }
}
