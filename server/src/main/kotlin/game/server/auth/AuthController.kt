package game.server.auth

import game.server.GameWorld
import game.shared.GameApi
import game.shared.KeyValues
import game.shared.Session
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import java.nio.charset.StandardCharsets

/**
 * Вход в аккаунт. Логин и пароль приходят текстом по строкам `username=…`, `password=…`,
 * ответ об успехе — `token=…`, `username=…`, `playerId=…`; отказ — код и причина.
 */
@RestController
class AuthController(private val accounts: Accounts, private val world: GameWorld) {
    @PostMapping(path = [GameApi.REGISTER], consumes = [MediaType.TEXT_PLAIN_VALUE], produces = [MediaType.TEXT_PLAIN_VALUE])
    fun register(@RequestBody body: String): ResponseEntity<String> {
        return answer {
            val (username, password) = credentials(body)
            accounts.register(username, password)
        }
    }

    @PostMapping(path = [GameApi.LOGIN], consumes = [MediaType.TEXT_PLAIN_VALUE], produces = [MediaType.TEXT_PLAIN_VALUE])
    fun login(@RequestBody body: String): ResponseEntity<String> {
        return answer {
            val (username, password) = credentials(body)
            accounts.login(username, password)
        }
    }

    /** Гостевой вход для клиентов без аккаунта — например, запущенных из Gradle. */
    @PostMapping(path = [GameApi.GUEST], produces = [MediaType.TEXT_PLAIN_VALUE])
    fun guest(): ResponseEntity<String> = answer { accounts.guest() }

    /** Аккаунт токена: так лаунчер проверяет сохранённую сессию. */
    @GetMapping(path = [GameApi.ME], produces = [MediaType.TEXT_PLAIN_VALUE])
    fun me(@RequestHeader(name = "Authorization", required = false) authorization: String?): ResponseEntity<String> {
        val token = GameApi.bearerToken(authorization) ?: return unauthorized()
        val session = accounts.byToken(token) ?: return unauthorized()
        return ok(session)
    }

    @PostMapping(path = [GameApi.LOGOUT])
    fun logout(@RequestHeader(name = "Authorization", required = false) authorization: String?): ResponseEntity<String> {
        GameApi.bearerToken(authorization)?.let { token ->
            accounts.revoke(token) { world.evictSession(token) }
        }
        return ResponseEntity.ok().contentType(TEXT).body("OK")
    }

    private fun credentials(body: String): Pair<String, String> {
        val values = KeyValues.decodeCredentials(body)
            ?: throw Accounts.Rejected(HttpStatus.BAD_REQUEST.value(), "Invalid credentials body")
        val username = values["username"] ?: throw Accounts.Rejected(HttpStatus.BAD_REQUEST.value(), "Username is required")
        val password = values["password"] ?: throw Accounts.Rejected(HttpStatus.BAD_REQUEST.value(), "Password is required")
        return username to password
    }

    private fun unauthorized() = ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(TEXT).body("Unauthorized")

    private inline fun answer(block: () -> Session): ResponseEntity<String> = try {
        ok(block())
    } catch (rejected: Accounts.Rejected) {
        ResponseEntity.status(rejected.status).contentType(TEXT).body(rejected.message)
    }

    private fun ok(session: Session): ResponseEntity<String> = ResponseEntity.ok().contentType(TEXT).body(
        KeyValues.encode(
            mapOf(
                "token" to session.token,
                "username" to session.username,
                "playerId" to session.playerId.toString(),
            ),
        ),
    )

    private companion object {
        val TEXT = MediaType("text", "plain", StandardCharsets.UTF_8)
    }
}
