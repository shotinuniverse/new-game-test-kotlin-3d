package game.server

import game.server.entities.Player
import game.shared.ClientCommand
import game.shared.GameApi
import game.shared.GameProtocol
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@SpringBootApplication(proxyBeanMethods = false)
class GameServer

fun main(args: Array<String>) {
    runApplication<GameServer>(*args)
}

@RestController
class GameController(private val world: GameWorld) {
    @PostMapping(
        path = [GameProtocol.PATH],
        consumes = [MediaType.TEXT_PLAIN_VALUE],
        produces = [MediaType.TEXT_PLAIN_VALUE],
    )
    fun command(
        @RequestHeader(name = GameProtocol.SESSION_HEADER, required = false) session: String?,
        @RequestHeader(name = "Authorization", required = false) authorization: String?,
        @RequestBody message: String,
    ): ResponseEntity<String> {
        val request = GameProtocol.parseRequest(message)
            ?: return ResponseEntity.badRequest().body("Bad command")
        // Секрет сессии один и тот же: его шлёт и заголовок протокола, и токен лаунчера
        val secret = session?.takeIf { it.isNotBlank() } ?: GameApi.bearerToken(authorization)
        // Хэширование пароля — сотни миллисекунд процессора: под замком мира его не считают,
        // иначе каждый вход задерживал бы тик и команды остальных игроков
        when (request) {
            is ClientCommand.Register -> {
                val player = try {
                    world.register(request.username, request.password, request.displayName)
                } catch (taken: DataIntegrityViolationException) {
                    // Два запроса об одном имени прошли проверку одновременно
                    null
                } ?: return ResponseEntity.badRequest().body("Username taken")
                return withSession(player.sessionToken, "REGISTERED ${player.id}")
            }
            is ClientCommand.Login -> {
                val player = world.login(request.username, request.password)
                    ?: return ResponseEntity.badRequest().body("Invalid credentials")
                return withSession(player.sessionToken, "LOGGED ${player.id}")
            }
            else -> Unit
        }
        // Команды и тик делят замок мира: обработчик только разбирает запрос и передаёт его симуляции.
        return world.locked {
            val actor = request.actorId()
            world.noteActivity(secret, actor)
            world.updateWorld()
            if (actor != null && world.heldByOther(secret, actor)) {
                return@locked ResponseEntity.status(401).body("Session is not valid")
            }
            when (request) {
                is ClientCommand.Join -> when (val joined = world.join(request.playerId, secret)) {
                    is GameWorld.JoinResult.Ok -> withSession(joined.token, GameProtocol.encodeSnapshot(joined.snapshot))
                    GameWorld.JoinResult.Unknown -> ResponseEntity.badRequest().body("Unknown player")
                    GameWorld.JoinResult.Unauthorized -> ResponseEntity.status(401).body("Session is not valid")
                    GameWorld.JoinResult.Conflict -> ResponseEntity.status(409).body("Player is already connected")
                }
                is ClientCommand.Move -> {
                    val snapshot = world.move(request.playerId, request.forward, request.strafe, request.turn)
                        ?: return@locked ResponseEntity.badRequest().body("Unknown player")
                    ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
                }
                is ClientCommand.Pose -> {
                    val snapshot = world.setPose(
                        request.playerId, request.x, request.y, request.z, request.yaw, request.respawnCount, request.blocking,
                    )
                        ?: return@locked ResponseEntity.badRequest().body("Unknown player")
                    ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
                }
                is ClientCommand.Snapshot -> {
                    val snapshot = world.refresh(request.playerId)
                        ?: return@locked ResponseEntity.badRequest().body("Unknown player")
                    ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
                }
                is ClientCommand.Attack -> {
                    val ok = world.attack(request.playerId, request.targetId)
                    if (!ok) return@locked ResponseEntity.badRequest().body("Attack failed")
                    val snapshot = world.snapshot(request.playerId)
                    ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
                }
                is ClientCommand.RaiseAttribute -> respond(world.raiseAttribute(request.playerId, request.attribute, request.target))
                is ClientCommand.Dress -> respond(world.dress(request.playerId, request.wardrobe))
                is ClientCommand.Equip -> respond(world.equip(request.playerId, request.weapon))
                is ClientCommand.Reload -> respond(world.reload(request.playerId))
                is ClientCommand.Fire -> respond(world.fire(request.playerId, request.pitch))
                is ClientCommand.Interact -> respond(world.interact(request.playerId, request.targetId))
                is ClientCommand.Buy -> respond(world.buy(request.playerId, request.itemId, request.requestKey))
                is ClientCommand.Use -> respond(world.use(request.playerId, request.invId))
                is ClientCommand.Sell -> respond(world.sell(request.playerId, request.invId))
                is ClientCommand.Drop -> respond(world.drop(request.playerId, request.invId))
                is ClientCommand.Leave -> {
                    if (!world.leave(request.playerId)) {
                        return@locked ResponseEntity.badRequest().body("Unknown player")
                    }
                    ResponseEntity.ok("OK")
                }
                // Вход и регистрация разобраны выше, до замка мира
                is ClientCommand.Register, is ClientCommand.Login ->
                    error("Account commands never reach the world lock")
            }
        }
    }

    private fun withSession(token: String?, body: String): ResponseEntity<String> {
        val response = ResponseEntity.ok()
        if (token != null) response.header(GameProtocol.SESSION_HEADER, token)
        return response.body(body)
    }

    private fun ClientCommand.actorId(): Long? = when (this) {
        is ClientCommand.OfPlayer -> playerId
        is ClientCommand.Join, is ClientCommand.Register, is ClientCommand.Login -> null
    }

    /** Сделка с предметом: успех отдаёт снимок, отказ — текст причины с кодом 400. */
    private fun respond(outcome: GameWorld.Outcome): ResponseEntity<String> = when (outcome) {
        is GameWorld.Outcome.Ok -> ResponseEntity.ok(GameProtocol.encodeSnapshot(outcome.snapshot))
        is GameWorld.Outcome.Refused -> ResponseEntity.badRequest().body(outcome.reason)
    }
}
