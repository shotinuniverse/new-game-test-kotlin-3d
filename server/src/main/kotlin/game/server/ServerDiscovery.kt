package game.server

import game.shared.LanDiscovery
import org.springframework.stereotype.Component
import org.springframework.context.event.EventListener
import org.springframework.boot.web.context.WebServerInitializedEvent
import jakarta.annotation.PreDestroy
import java.net.DatagramSocket
import java.net.InetSocketAddress

@Component
class ServerDiscovery {
    private var socket: DatagramSocket? = null

    @EventListener
    fun ready(event: WebServerInitializedEvent) {
        // Honour loopback-only servers. A hosted game explicitly binds to 0.0.0.0.
        val address = event.applicationContext.environment.getProperty("server.address", "127.0.0.1")
        try {
            val listener = DatagramSocket(InetSocketAddress(address, LanDiscovery.PORT))
            socket = listener
            Thread({ LanDiscovery.serve(listener, event.webServer.port) }, "server-discovery").apply {
                isDaemon = true
                start()
            }
        } catch (error: java.net.SocketException) {
            org.slf4j.LoggerFactory.getLogger(javaClass).warn("LAN discovery unavailable: {}", error.message)
        }
    }

    @PreDestroy
    fun close() { socket?.close() }
}
