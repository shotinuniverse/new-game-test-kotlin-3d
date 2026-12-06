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
            saveSession(link.selfId, link.sessionToken)
        } else {
            link.adoptSession(savedId.second)
            try {
                link.join(savedId.first)
                saveSession(link.selfId, link.sessionToken)
            } catch (error: GameResponseException) {
                when (error.status) {
                    400, 401 -> {
                        link.clearSession()
                        link.join()
                        saveSession(link.selfId, link.sessionToken)
                    }
                    409 -> {
                        link.clearSession()
                        link.join() // Второе окно входит гостем, сохраняя сессию первого.
                    }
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

// Id и секрет сессии между запусками: одна строка «id token». Старый файл из одного числа
// владение не доказывает, поэтому такой записью не входим.
private val playerIdFile = java.nio.file.Path.of(System.getProperty("user.home"), ".game-client-id")

private fun loadSavedPlayerId(): Pair<Long, String>? = runCatching {
    val parts = java.nio.file.Files.readString(playerIdFile).trim().split(' ')
    if (parts.size != 2) return null
    val id = parts[0].toLongOrNull()?.takeIf { it > 0 } ?: return null
    id to parts[1]
}.getOrNull()

private fun saveSession(id: Long, token: String?) {
    if (token == null) return
    runCatching { java.nio.file.Files.writeString(playerIdFile, "$id $token") }
        .onFailure { System.err.println("Could not save player session: ${it.message}") }
}
