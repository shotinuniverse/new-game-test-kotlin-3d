package game.client

import game.shared.GameProtocol
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

fun main(args: Array<String>) {
    if (args.firstOrNull() != "--connect") {
        require(args.isEmpty()) { "Usage: client [--connect [URL]]" }
        GameWindow().run()
        return
    }
    val endpoint = URI.create(args.getOrNull(1) ?: "http://127.0.0.1:8080${GameProtocol.PATH}")
    val request = HttpRequest.newBuilder(endpoint)
        .timeout(Duration.ofSeconds(5))
        .header("Content-Type", "text/plain; charset=UTF-8")
        .POST(HttpRequest.BodyPublishers.ofString(GameProtocol.HELLO))
        .build()

    HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()
        .use { httpClient ->
            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            println("Sent: ${GameProtocol.HELLO}")
            check(response.statusCode() == 200) {
                "Expected status 200, received ${response.statusCode()}: ${response.body()}"
            }
            val reply = response.body()
            check(reply == GameProtocol.WELCOME) { "Expected ${GameProtocol.WELCOME}, received $reply" }
            println("Received: $reply")
        }
}
