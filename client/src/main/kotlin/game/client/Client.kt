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
    try {
        link.join()
        return link
    } catch (error: Exception) {
        link.close()
        System.err.println("Server is unavailable (${error.message}), starting offline")
        return null
    }
}
