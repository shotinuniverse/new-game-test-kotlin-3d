package game.server

import game.shared.GameApi
import game.shared.GameProtocol
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@SpringBootApplication(proxyBeanMethods = false)
class GameServer

fun main(args: Array<String>) {
    val profileExplicit = DatabaseProfile.isProfileExplicitlySet(args)
    val usePostgres = !profileExplicit && DatabaseProfile.isPostgresAvailable()
    if (usePostgres) {
        println("PostgreSQL доступен — запускаю сервер с профилем ${DatabaseProfile.POSTGRES}")
    } else if (!profileExplicit) {
        println("PostgreSQL недоступен — запускаю сервер на встроенной H2")
    }
    runApplication<GameServer>(*args) {
        if (usePostgres) setAdditionalProfiles(DatabaseProfile.POSTGRES)
    }
}

@RestController
class GameController(private val game: GameService) {
    @GetMapping(path = [GameProtocol.PROTOCOL_PATH], produces = [MediaType.TEXT_PLAIN_VALUE])
    fun protocol(): ResponseEntity<String> =
        ResponseEntity.ok()
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
            .body(GameProtocol.protocolBody())

    @PostMapping(
        path = [GameProtocol.PATH],
        consumes = [MediaType.TEXT_PLAIN_VALUE],
        produces = [MediaType.TEXT_PLAIN_VALUE],
    )
    fun command(
        @RequestHeader(name = GameProtocol.SESSION_HEADER, required = false) session: String?,
        @RequestHeader(name = GameProtocol.VERSION_HEADER, required = false) protocol: String?,
        @RequestHeader(name = "Authorization", required = false) authorization: String?,
        @RequestHeader(name = GameProtocol.COMBAT_ACK_HEADER, required = false) combatAck: String?,
        @RequestHeader(name = GameProtocol.COMBAT_STREAM_HEADER, required = false) combatStream: String?,
        @RequestHeader(name = GameProtocol.TRADE_KEY_HEADER, required = false) tradeKey: String?,
        @RequestHeader(name = "X-City-Overview", required = false) overview: String?,
        @RequestBody message: String,
    ): ResponseEntity<String> {
        if (!GameProtocol.protocolMatches(protocol)) {
            return protocolResponse(HttpStatus.UPGRADE_REQUIRED, "Protocol ${GameProtocol.VERSION} required")
        }
        val request = GameProtocol.parseRequest(message)
            ?: return protocolResponse(HttpStatus.BAD_REQUEST, "Bad command")
        // Секрет сессии один и тот же: его шлёт и заголовок протокола, и токен лаунчера
        val secret = session?.takeIf { it.isNotBlank() } ?: GameApi.bearerToken(authorization)
        val acknowledgedEvent = if (combatAck == null) 0L else
            combatAck.toLongOrNull()?.takeIf { it >= 0 }
                ?: return protocolResponse(HttpStatus.BAD_REQUEST, "Invalid combat acknowledgement")
        if (tradeKey != null && !GameProtocol.validTradeKey(tradeKey)) {
            return protocolResponse(HttpStatus.BAD_REQUEST, "Invalid trade key")
        }
        val reply = try {
            game.command(request, secret, combatStream, acknowledgedEvent, tradeKey, overview == "1")
        } catch (_: java.util.concurrent.TimeoutException) {
            return protocolResponse(HttpStatus.SERVICE_UNAVAILABLE, "Persistence timed out")
        }
        return when (reply) {
            is GameService.Reply.Text -> protocolResponse(reply.status, reply.body, reply.token)
            is GameService.Reply.Snapshot ->
                protocolResponse(HttpStatus.OK, GameProtocol.encodeSnapshot(reply.snapshot), reply.token)
        }
    }

    private fun protocolResponse(status: HttpStatus, body: String, token: String? = null): ResponseEntity<String> {
        val response = ResponseEntity.status(status)
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
        if (token != null) response.header(GameProtocol.SESSION_HEADER, token)
        return response.body(body)
    }
}
