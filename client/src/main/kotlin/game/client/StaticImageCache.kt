package game.client

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

/** Network and disk work stay off the rendering thread; OpenGL only sees decoded images. */
internal class StaticImageCache(
    endpoint: URI,
    root: Path = Path.of(System.getProperty("user.home"), ".game-client", "static-images"),
) {
    private val server = URI(endpoint.scheme, null, endpoint.host, endpoint.port, "/", null, null)
    private val dir = root.resolve(hash(server.toASCIIString().toByteArray()))
    private val images = ConcurrentHashMap<String, BufferedImage>()
    private val loading = ConcurrentHashMap.newKeySet<String>()

    fun image(key: String): BufferedImage? = images[key]

    fun load(key: String) {
        require(key.matches(Regex("[A-Za-z0-9_-]{1,128}")))
        if (!loading.add(key)) return
        Thread({
            try { refresh(key) } finally { loading.remove(key) }
        }, "static-image-$key").apply { isDaemon = true; start() }
    }

    internal fun refresh(key: String) {
        require(key.matches(Regex("[A-Za-z0-9_-]{1,128}")))
        val file = dir.resolve("$key.png")
        val cached = runCatching { Files.readAllBytes(file) }.getOrNull()
        val cachedImage = cached?.let(::decode)
        if (cachedImage != null) images[key] = cachedImage
        try {
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build().use { http ->
                val request = HttpRequest.newBuilder(server.resolve("/static-images/$key"))
                    .timeout(Duration.ofSeconds(5)).GET()
                if (cached != null && cachedImage != null) request.header("If-None-Match", "\"${hash(cached)}\"")
                val response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
                if (response.statusCode() != 200) return
                val bytes = response.body()
                val decoded = decode(bytes) ?: return
                images[key] = decoded
                runCatching {
                    Files.createDirectories(dir)
                    val temp = Files.createTempFile(dir, "image-", ".tmp")
                    try {
                        Files.write(temp, bytes)
                        Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    } finally { Files.deleteIfExists(temp) }
                }.onFailure { System.err.println("Could not cache image $key: ${it.message}") }
            }
        } catch (error: Exception) {
            System.err.println("Could not update image $key: ${error.message}")
        }
    }

    private fun decode(bytes: ByteArray): BufferedImage? = runCatching {
        if (bytes.size > 4 * 1024 * 1024) null else ImageIO.read(ByteArrayInputStream(bytes))
    }.getOrNull()

    private fun hash(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
}
