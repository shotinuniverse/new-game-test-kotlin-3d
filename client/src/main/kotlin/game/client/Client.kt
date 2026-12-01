package game.client

import game.shared.GameProtocol
import java.net.URI
import game.shared.ClientCommand

fun main(args: Array<String>) {
    val headless = args.firstOrNull() == "--connect"
    require(args.size <= if (headless) 2 else 1) {
        "Usage: client [URL] | client --connect [URL]"
    }
    val endpoint = URI.create(
        (if (headless) args.getOrNull(1) else args.firstOrNull())
            ?: "http://127.0.0.1:8080${GameProtocol.PATH}",
    )
    val link = ServerLink(endpoint)
    try {
        val joined = link.join()
        if (headless) {
            println(GameProtocol.encodeSnapshot(joined))
            Thread.sleep(100)
            println(GameProtocol.encodeSnapshot(link.move(1, 0, 0)))
            return
        }
        link.startSync()
        GameWindow(link).run()
    } finally {
        link.close()
    }
}
