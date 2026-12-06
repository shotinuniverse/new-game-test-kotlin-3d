package game.client

import game.shared.GameProtocol
import java.net.URI

fun main(args: Array<String>) {
    val headless = args.firstOrNull() == "--connect"
    require(args.size <= if (headless) 2 else 1) {
        "Usage: client [URL] | client --connect [URL]"
    }
    val endpoint = URI.create(
        (if (headless) args.getOrNull(1) else args.firstOrNull())
            ?: "http://127.0.0.1:8080${GameProtocol.PATH}",
    )
    val link = connect(endpoint)
    if (link == null) {
        // Без сервера игра остаётся играбельной: мир и физика локальные
        check(!headless) { "Server is unavailable at $endpoint" }
        GameWindow(null).run()
        return
    }
    try {
        val joined = link.snapshot
        if (headless) {
            println(GameProtocol.encodeSnapshot(joined))
            Thread.sleep(100)
            println(GameProtocol.encodeSnapshot(link.move(1, 0, 0)))
            println(GameProtocol.encodeSnapshot(link.reportPose(1.25f, 0.5f, -2.5f, 1.5f)))
            return
        }
        link.startSync()
        GameWindow(link).run()
    } finally {
        link.close()
    }
}

/** Подключается к серверу; если он недоступен — печатает причину и возвращает null (игра идёт офлайн). */
private fun connect(endpoint: URI): ServerLink? {
    val link = ServerLink(endpoint)
    val savedId = loadSavedPlayerId()
    try {
        if (savedId == null) {
            link.join()
            savePlayerId(link.selfId)
        } else {
            try {
                link.join(savedId)
            } catch (error: GameResponseException) {
                when (error.status) {
                    400 -> {
                        link.join()
                        savePlayerId(link.selfId)
                    }
                    409 -> link.join() // Второе окно входит гостем, сохраняя id первого.
                    else -> throw error
                }
            }
        }
        return link
    } catch (error: Exception) {
        link.close()
        System.err.println("Server is unavailable (${error.message}), starting offline")
        return null
    }
}

// Id игрока между запусками лежит в файле рядом с домашней папкой: одна строка, число
private val playerIdFile = java.nio.file.Path.of(System.getProperty("user.home"), ".game-client-id")

private fun loadSavedPlayerId(): Long? = runCatching {
    java.nio.file.Files.readString(playerIdFile).trim().toLongOrNull()?.takeIf { it > 0 }
}.getOrNull()

private fun savePlayerId(id: Long) {
    runCatching { java.nio.file.Files.writeString(playerIdFile, id.toString()) }
        .onFailure { System.err.println("Could not save player id: ${it.message}") }
}
