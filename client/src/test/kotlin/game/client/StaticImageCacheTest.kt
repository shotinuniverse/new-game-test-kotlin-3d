package game.client

import com.sun.net.httpserver.HttpServer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class StaticImageCacheTest {
    @Test
    fun `cache loads offline and updates when server image changes`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var png = png(0xff123456.toInt())
        var conditional = false
        server.createContext("/static-images/heart-hp") { exchange ->
            val tag = "\"${HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png))}\""
            conditional = exchange.requestHeaders.getFirst("If-None-Match") == tag
            if (conditional) exchange.sendResponseHeaders(304, -1)
            else {
                exchange.responseHeaders.add("ETag", tag)
                exchange.sendResponseHeaders(200, png.size.toLong())
                exchange.responseBody.use { it.write(png) }
            }
            exchange.close()
        }
        server.start()
        val endpoint = URI.create("http://127.0.0.1:${server.address.port}/game")
        val root = Files.createTempDirectory("static-image-cache")
        try {
            val cache = StaticImageCache(endpoint, root)
            cache.refresh("heart-hp")
            assertEquals(0xff123456.toInt(), cache.image("heart-hp")!!.getRGB(0, 0))
            cache.refresh("heart-hp")
            assertEquals(true, conditional)
            png = png(0xffabcdef.toInt())
            cache.refresh("heart-hp")
            assertEquals(0xffabcdef.toInt(), cache.image("heart-hp")!!.getRGB(0, 0))
        } finally { server.stop(0) }
        val offline = StaticImageCache(endpoint, root)
        offline.refresh("heart-hp")
        assertNotNull(offline.image("heart-hp"))
        assertEquals(0xffabcdef.toInt(), offline.image("heart-hp")!!.getRGB(0, 0))
    }

    private fun png(color: Int): ByteArray {
        val image = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, color)
        return ByteArrayOutputStream().use { output -> ImageIO.write(image, "png", output); output.toByteArray() }
    }
}
