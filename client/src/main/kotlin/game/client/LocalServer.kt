package game.client

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import game.shared.GameProtocol

internal object LocalServer {
    private var process: Process? = null
    fun start(): String? {
        val endpoint = URI("http://127.0.0.1:8080" + GameProtocol.PROTOCOL_PATH)
        val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build()
        fun ready() = runCatching {
            http.send(HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(1)).build(),
                HttpResponse.BodyHandlers.ofString()).let {
                it.statusCode() == 200 && it.headers().firstValue(GameProtocol.VERSION_HEADER).orElse("") == GameProtocol.VERSION.toString()
            }
        }.getOrDefault(false)
        if (ready()) return "На порту 8080 уже работает сервер. Подключитесь по адресу 127.0.0.1."
        val lib = Path.of(LocalServer::class.java.protectionDomain.codeSource.location.toURI()).parent
        val jar = lib.resolve("server.jar")
        if (!Files.isRegularFile(jar)) return "Сервер не найден. Установите свежую сборку лаунчера."
        val root = Path.of(System.getProperty("user.home"), ".game-client", "host")
        return runCatching {
            Files.createDirectories(root)
            val executable = Path.of(System.getProperty("java.home"), "bin", "java").toString()
            val child = ProcessBuilder(executable, "-jar", jar.toString(), "--server.address=0.0.0.0")
                .directory(root.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(root.resolve("server.log").toFile())).start()
            process = child
            Runtime.getRuntime().addShutdownHook(Thread { child.destroy(); child.waitFor(10, java.util.concurrent.TimeUnit.SECONDS) })
            val until = System.nanoTime() + Duration.ofSeconds(60).toNanos()
            while (child.isAlive && System.nanoTime() < until) {
                if (ready()) return null
                Thread.sleep(300)
            }
            child.destroy()
            "Сервер не запустился. Подробности в " + root.resolve("server.log")
        }.getOrElse { "Не удалось запустить сервер — " + it.message }
    }
}
