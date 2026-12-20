package game.shared

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Ответ сервера с ошибкой: код и текст причины. */
class ApiError(val status: Int, val body: String) : IOException("HTTP $status: $body")

/** Открытая сессия: токен подписывает игровые команды, игрок — владелец аккаунта. */
data class Session(val token: String, val username: String, val playerId: Long)

/**
 * Обращения к серверу вне игры: аккаунты и обновления. Адрес [server] — корень сервера
 * (`http://127.0.0.1:8080`), игровой адрес получается из него добавлением [GameProtocol.PATH].
 */
class GameApi(
    private val server: URI,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
) : AutoCloseable {
    companion object {
        const val REGISTER = "/auth/register"
        const val LOGIN = "/auth/login"
        const val GUEST = "/auth/guest"
        const val ME = "/auth/me"
        const val LOGOUT = "/auth/logout"
        const val MANIFEST = "/update/manifest"
        const val DOWNLOAD = "/update/download"
        const val PROTOCOL = GameProtocol.PROTOCOL_PATH

        private const val BEARER = "Bearer "
        private val PROTOCOL_TIMEOUT = Duration.ofSeconds(5)

        fun authorization(token: String): String = BEARER + token

        /** Токен из заголовка Authorization; null, если его нет или схема не Bearer. */
        fun bearerToken(authorization: String?): String? = authorization
            ?.takeIf { it.startsWith(BEARER, ignoreCase = true) }
            ?.substring(BEARER.length)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        /** Тело запроса входа: логин и пароль по строке. */
        fun credentials(username: String, password: String): String =
            KeyValues.encode(mapOf("username" to username, "password" to password))
    }

    /** Новый аккаунт: его игрок начинает с нулевым прогрессом. */
    fun register(username: String, password: String): Session = openSession(REGISTER, credentials(username, password))

    fun login(username: String, password: String): Session = openSession(LOGIN, credentials(username, password))

    /** Гость без аккаунта — отдельный игрок со своим прогрессом. */
    fun guest(): Session = openSession(GUEST, "")

    /** Аккаунт токена; null, если сессия неизвестна, истекла или отозвана. */
    fun me(token: String): Session? {
        val response = send(GET(ME).header("Authorization", authorization(token)))
        return if (response.statusCode() == 401) null else session(response)
    }

    /** Отзывает токен; уже отозванный токен ошибки не вызывает. */
    fun logout(token: String) {
        val response = send(POST(LOGOUT, "").header("Authorization", authorization(token)))
        if (response.statusCode() >= 500) throw ApiError(response.statusCode(), response.body())
    }

    /** Что сейчас опубликовано на сервере. */
    fun manifest(): UpdateManifest = UpdateManifest.parse(text(GET(MANIFEST)))

    /** Версия игрового протокола, на которой говорит сервер. */
    fun protocol(): Int {
        val body = text(GET(PROTOCOL, PROTOCOL_TIMEOUT)).trim()
        return body.toIntOrNull() ?: throw IOException("Server sent a bad protocol version")
    }

    /**
     * Скачивает опубликованный архив и передаёт его поток в [consume]. Архив читается целиком,
     * чтобы можно было сверить контрольную сумму; [progress] получает число полученных байт.
     */
    fun <T> download(progress: (Long) -> Unit = {}, consume: (InputStream) -> T): T {
        val response = http.send(GET(DOWNLOAD).build(), HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() != 200) {
            response.body().close()
            throw ApiError(response.statusCode(), "Could not download the update")
        }
        return response.body().use { consume(CountingInputStream(it, progress)) }
    }

    override fun close() = http.close()

    private fun openSession(path: String, body: String): Session = session(send(POST(path, body)))

    private fun session(response: HttpResponse<String>): Session {
        val values = KeyValues.decode(text(response))
        return Session(
            token = values["token"] ?: throw IOException("Server sent no session token"),
            username = values["username"].orEmpty(),
            playerId = values["playerId"]?.toLongOrNull() ?: -1L,
        )
    }

    private fun text(request: HttpRequest.Builder): String = text(send(request))

    /** Тело успешного ответа; ответ с ошибкой превращает в [ApiError] с его кодом и текстом. */
    private fun text(response: HttpResponse<String>): String {
        if (response.statusCode() !in 200..299) throw ApiError(response.statusCode(), response.body())
        return response.body()
    }

    private fun send(request: HttpRequest.Builder): HttpResponse<String> =
        http.send(request.build(), HttpResponse.BodyHandlers.ofString())

    private fun POST(path: String, body: String): HttpRequest.Builder =
        HttpRequest.newBuilder(server.resolve(path))
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "text/plain; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(body))

    private fun GET(path: String, timeout: Duration = Duration.ofSeconds(30)): HttpRequest.Builder =
        HttpRequest.newBuilder(server.resolve(path)).timeout(timeout).GET()
}

/** Считает прочитанные байты и сообщает их число: прогресс загрузки обновления. */
private class CountingInputStream(input: InputStream, private val progress: (Long) -> Unit) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int = super.read().also { if (it >= 0) report(1) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, length).also { if (it > 0) report(it) }

    private fun report(bytes: Int) {
        count += bytes
        progress(count)
    }
}
