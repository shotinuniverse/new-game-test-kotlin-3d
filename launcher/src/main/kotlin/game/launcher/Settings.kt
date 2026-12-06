package game.launcher

import game.shared.GameProtocol
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

/** Куда подключается лаунчер и запущенная им игра. */
class Settings(val server: URI) {
    /** Игровой адрес: тот же сервер, что и у лаунчера. */
    val gameEndpoint: URI = URI(server.scheme, null, server.host, server.port, GameProtocol.PATH, null, null)

    companion object {
        const val DEFAULT_SERVER = "http://127.0.0.1:8080"
        const val SERVER_FILE = "server.txt"

        /** Адрес задаёт переменная окружения GAME_SERVER, затем `server.txt` в каталоге установки. */
        fun load(root: Path): Settings {
            val address = System.getenv("GAME_SERVER")?.takeIf { it.isNotBlank() }
                ?: runCatching { Files.readString(root.resolve(SERVER_FILE)).trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: DEFAULT_SERVER
            return Settings(runCatching { URI.create(address.trim().trimEnd('/')) }.getOrElse {
                System.err.println("Bad server address '$address', using $DEFAULT_SERVER")
                URI.create(DEFAULT_SERVER)
            })
        }
    }
}
