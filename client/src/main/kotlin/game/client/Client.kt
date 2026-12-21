package game.client

import game.shared.GameApi
import game.shared.GameProtocol
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

fun main(args: Array<String>) {
    val options = Options.parse(args)
    var endpoint = URI.create(
        options.url ?: "http://127.0.0.1:8080${GameProtocol.PATH}",
    )
    // Токен сессии выдаёт лаунчер после входа; клиент, запущенный без него, входит гостем
    val token = options.token ?: System.getenv("GAME_TOKEN")?.takeIf { it.isNotBlank() }
    if (options.headless) {
        val connection = connect(endpoint, token)
        val link = checkNotNull(connection.link) { "Server is unavailable at $endpoint: ${connection.reason}" }
        link.use {
            println(GameProtocol.encodeSnapshot(link.snapshot))
            Thread.sleep(100)
            println(GameProtocol.encodeSnapshot(link.move(1, 0, 0)))
            println(GameProtocol.encodeSnapshot(link.reportPose(1.25f, 0.5f, -2.5f, 1.5f)))
        }
        return
    }

    var activeToken = token
    var mainMenu = true
    val graphics = GraphicsOptions()
    while (true) {
        val link = if (mainMenu) null else connect(endpoint, activeToken, tokenStoreFor(endpoint)).link
        val window = GameWindow(link, mainMenu, graphics, endpoint)
        val destination = try {
            link?.startSync()
            window.run()
        } finally {
            link?.close()
        }
        when (destination) {
            GameWindow.Destination.EXIT -> return
            GameWindow.Destination.MAIN_MENU -> mainMenu = true
            GameWindow.Destination.PLAY -> mainMenu = false
            GameWindow.Destination.NETWORK -> {
                val choice = javax.swing.JOptionPane.showOptionDialog(null,
                    "Создайте сервер или подключитесь к другу по адресу VPN.",
                    "Игра по сети", javax.swing.JOptionPane.DEFAULT_OPTION,
                    javax.swing.JOptionPane.QUESTION_MESSAGE, null,
                    arrayOf("Создать сервер", "Подключиться по IP", "Найти серверы", "Назад"), "Создать сервер")
                if (choice == 0) {
                    val failure = LocalServer.start()
                    if (failure == null) {
                        endpoint = URI("http://127.0.0.1:8080" + GameProtocol.PATH)
                        activeToken = null
                        mainMenu = false
                    } else javax.swing.JOptionPane.showMessageDialog(null, failure)
                    continue
                }
                if (choice !in 1..2) continue
                val address = if (choice == 2) {
                    val servers = runCatching { game.shared.LanDiscovery.find() }.getOrElse {
                        javax.swing.JOptionPane.showMessageDialog(null, "Не удалось выполнить поиск — " + it.message)
                        emptyList()
                    }
                    if (servers.isEmpty()) {
                        javax.swing.JOptionPane.showMessageDialog(null,
                            "Серверы не найдены. Проверьте запуск сервера и доступ к UDP 18080 или подключитесь по IP.")
                        null
                    } else javax.swing.JOptionPane.showInputDialog(null, "Выберите сервер", "Серверы в сети",
                        javax.swing.JOptionPane.QUESTION_MESSAGE, null, servers.toTypedArray(), servers.first()) as? String
                } else javax.swing.JOptionPane.showInputDialog(
                    null, "Введите IP-адрес сервера в Radmin VPN или Hamachi и порт", "Игра по сети",
                    javax.swing.JOptionPane.QUESTION_MESSAGE,
                )
                if (!address.isNullOrBlank()) {
                    val selected = runCatching {
                        val value = address.trim()
                        val uri = URI.create(if (value.contains("://")) value else "http://$value")
                        require(uri.scheme in listOf("http", "https") && uri.host != null && uri.userInfo == null)
                        URI(uri.scheme, null, uri.host, if (uri.port == -1) 8080 else uri.port, GameProtocol.PATH, null, null)
                    }.getOrNull()
                    if (selected == null) {
                        javax.swing.JOptionPane.showMessageDialog(null, "Некорректный адрес сервера")
                    } else {
                        val connection = connect(selected, null, tokenStoreFor(selected))
                        if (connection.link == null) {
                            javax.swing.JOptionPane.showMessageDialog(null,
                                "Не удалось подключиться к $selected. Проверьте адрес и запуск сервера.")
                        } else {
                            connection.link.close()
                            endpoint = selected
                            activeToken = null
                            mainMenu = false
                        }
                    }
                }
            }
        }
    }
}

/** Аргументы запуска: `client [URL] [--token ТОКЕН]` или `client --connect [URL]`. */
internal data class Options(val headless: Boolean, val url: String?, val token: String?) {
    companion object {
        private const val USAGE = "Usage: client [--token TOKEN] [URL] | client --connect [URL]"

        fun parse(args: Array<String>): Options {
            var headless = false
            var url: String? = null
            var token: String? = null
            var index = 0
            while (index < args.size) {
                when (val argument = args[index]) {
                    "--connect" -> headless = true
                    "--token" -> {
                        index++
                        token = args.getOrNull(index)?.takeIf { it.isNotEmpty() }
                            ?: throw IllegalArgumentException(USAGE)
                    }
                    else -> {
                        require(url == null) { USAGE }
                        url = argument
                    }
                }
                index++
            }
            return Options(headless, url, token)
        }
    }
}

/** Итог подключения: без [link] игра идёт без сервера, а [reason] объясняет почему. */
internal data class Connection(val link: ServerLink?, val reason: String?)

/**
 * Подключается к серверу: с токеном — под его аккаунтом, без токена — гостем, чья сессия
 * запоминается в [tokenStore], чтобы следующий запуск продолжил тот же прогресс.
 * Если войти не удалось, объясняет почему: без сервера игра остаётся играбельной.
 */
internal fun connect(endpoint: URI, token: String?, tokenStore: Path = guestTokenFile): Connection {
    try {
        if (token != null) {
            val link = joined(endpoint, token)
            if (link != null) return Connection(link, null)
            return offline("session is not valid, sign in again with the launcher")
        }
        loadSavedToken(tokenStore)?.let { saved ->
            val link = joined(endpoint, saved)
            if (link != null) return Connection(link, null)
        }
        // Сохранённой гостевой сессии нет или она кончилась — заводится новая
        val guest = GameApi(endpoint.resolve("/")).use { it.guest() }
        runCatching { Files.writeString(tokenStore, guest.token) }
            .onFailure { System.err.println("Could not save the guest session: ${it.message}") }
        val link = joined(endpoint, guest.token)
        if (link != null) return Connection(link, null)
        return offline("server refused the guest session")
    } catch (error: Exception) {
        return offline(
            when {
                error is GameResponseException && error.status == 409 ->
                    // Аккаунт уже в мире: например, прошлое окно игры закрылось аварийно меньше 30 секунд назад
                    "this account is already in the game"
                error is GameResponseException && error.status == 426 ->
                    "game protocol does not match the server"
                error.message?.contains("protocol", ignoreCase = true) == true ->
                    "game protocol does not match the server"
                else -> "server is unavailable (${error.message})"
            },
        )
    }
}

/** Открывает мир под токеном; null, если токен недействителен — истёк или отозван. */
private fun joined(endpoint: URI, token: String): ServerLink? {
    val link = ServerLink(endpoint, token)
    return try {
        // Токен аккаунта и секрет сессии — одно значение: JOIN по нему находит игрока
        link.adoptSession(token)
        link.join()
        link
    } catch (error: GameResponseException) {
        link.close()
        if (error.status == 401) null else throw error
    }
}

private fun offline(reason: String): Connection {
    System.err.println("Starting offline: $reason")
    return Connection(null, reason)
}

// Гостевой токен между запусками лежит в файле рядом с домашней папкой: одна строка
private val guestTokenFile = Path.of(System.getProperty("user.home"), ".game-client-session")

private fun loadSavedToken(store: Path): String? = runCatching {
    Files.readString(store).trim().takeIf { it.isNotEmpty() }
}.getOrNull()

private fun tokenStoreFor(endpoint: URI): Path {
    val key = "${endpoint.scheme}_${endpoint.host}_${if (endpoint.port == -1) 8080 else endpoint.port}"
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
    return Path.of(System.getProperty("user.home"), ".game-client-session-$key")
}
