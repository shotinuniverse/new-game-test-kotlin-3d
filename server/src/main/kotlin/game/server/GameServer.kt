package game.server

import game.server.auth.Sessions
import game.server.entities.Player
import game.shared.ClientCommand
import game.shared.GameApi
import game.shared.GameProtocol
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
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
class GameController(private val world: GameWorld, private val sessions: Sessions) {
    @PostMapping(
        path = [GameProtocol.PATH],
        consumes = [MediaType.TEXT_PLAIN_VALUE],
        produces = [MediaType.TEXT_PLAIN_VALUE],
    )
    // Команды и тик делят замок мира: обработчик только разбирает запрос и передаёт его симуляции.
    fun command(
        @RequestHeader(name = GameProtocol.SESSION_HEADER, required = false) session: String?,
        @RequestBody message: String,
    ): ResponseEntity<String> = world.locked {
        val request = GameProtocol.parseRequest(message)
            ?: return@locked ResponseEntity.badRequest().body("Bad command")
        val actor = request.actorId()
        world.noteActivity(session, actor)
        world.updateWorld()
        if (actor != null && !world.authorize(session, actor)) {
            return@locked ResponseEntity.status(401).body("Session is not valid")
        }
        when (request) {
            is ClientCommand.Join -> when (val joined = world.join(0, session)) {
                is GameWorld.JoinResult.Ok -> withSession(joined.token, GameProtocol.encodeSnapshot(joined.snapshot))
                GameWorld.JoinResult.Unknown -> ResponseEntity.badRequest().body("Unknown player")
                GameWorld.JoinResult.Unauthorized -> ResponseEntity.status(401).body("Session is not valid")
                GameWorld.JoinResult.Conflict -> ResponseEntity.status(409).body("Player is already connected")
            }
            is ClientCommand.Register -> {
                val player = world.register(request.username, request.password, request.displayName)
                    ?: return@locked ResponseEntity.badRequest().body("Username taken")
                withSession(player.sessionToken, "REGISTERED ${player.id}")
            }
            is ClientCommand.Login -> {
                val player = world.login(request.username, request.password)
                    ?: return@locked ResponseEntity.badRequest().body("Invalid credentials")
                withSession(player.sessionToken, "LOGGED ${player.id}")
            }
            is ClientCommand.Move -> {
                val snapshot = world.move(request.playerId, request.forward, request.strafe, request.turn)
                    ?: return@locked ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Pose -> {
                val snapshot = world.setPose(
                    request.playerId, request.x, request.y, request.z, request.yaw, request.respawnCount,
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
        }
    }

    private fun withSession(token: String?, body: String): ResponseEntity<String> {
        val response = ResponseEntity.ok()
        if (token != null) response.header(GameProtocol.SESSION_HEADER, token)
        return response.body(body)
    }

    private fun ClientCommand.actorId(): Long? = when (this) {
        is ClientCommand.Move -> playerId
        is ClientCommand.Pose -> playerId
        is ClientCommand.Snapshot -> playerId
        is ClientCommand.Attack -> playerId
        is ClientCommand.Interact -> playerId
        is ClientCommand.Buy -> playerId
        is ClientCommand.Use -> playerId
        is ClientCommand.Sell -> playerId
        is ClientCommand.Drop -> playerId
        is ClientCommand.Leave -> playerId
        is ClientCommand.Join, is ClientCommand.Register, is ClientCommand.Login -> null
    }

    /** Сделка с предметом: успех отдаёт снимок, отказ — текст причины с кодом 400. */
    private fun respond(outcome: GameWorld.Outcome): ResponseEntity<String> = when (outcome) {
        is GameWorld.Outcome.Ok -> ResponseEntity.ok(GameProtocol.encodeSnapshot(outcome.snapshot))
        is GameWorld.Outcome.Refused -> ResponseEntity.badRequest().body(outcome.reason)
    }
}
