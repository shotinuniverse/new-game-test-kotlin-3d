package game.server

import game.server.auth.Sessions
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
    // Запросы меняют общий мир и должны завершать транзакцию по очереди.
    @Synchronized
    fun command(
        @RequestBody message: String,
        @RequestHeader(name = "Authorization", required = false) authorization: String?,
    ): ResponseEntity<String> {
        val request = GameProtocol.parseRequest(message)
            ?: return ResponseEntity.badRequest().body("Bad command")
        // Игрок определяется токеном сессии в заголовке Authorization: без него игра недоступна
        val playerId = sessions.playerId(GameApi.bearerToken(authorization))
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Unauthorized")
        world.updateWorld()
        return when (request) {
            ClientCommand.Join -> join(playerId)
            is ClientCommand.OfPlayer -> execute(request, playerId)
        }
    }

    private fun join(playerId: Long): ResponseEntity<String> {
        if (world.isJoined(playerId)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("Player is already connected")
        }
        val snapshot = world.join(playerId) ?: return ResponseEntity.badRequest().body("Unknown player")
        return ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
    }

    /** Команда идёт от имени игрока из сессии: чужой id в ней отклоняется. */
    private fun execute(request: ClientCommand.OfPlayer, playerId: Long): ResponseEntity<String> {
        if (request.playerId != playerId) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Session belongs to another player")
        }
        return when (request) {
            is ClientCommand.Move -> {
                val snapshot = world.move(playerId, request.forward, request.strafe, request.turn)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Pose -> {
                val snapshot = world.setPose(
                    playerId, request.x, request.y, request.z, request.yaw, request.respawnCount,
                )
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Snapshot -> {
                val snapshot = world.refresh(playerId)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Attack -> {
                if (!world.attack(playerId, request.targetId)) {
                    return ResponseEntity.badRequest().body("Attack failed")
                }
                ResponseEntity.ok(GameProtocol.encodeSnapshot(world.snapshot(playerId)))
            }
            is ClientCommand.Interact -> respond(world.interact(playerId, request.targetId))
            is ClientCommand.Buy -> respond(world.buy(playerId, request.itemId))
            is ClientCommand.Use -> respond(world.use(playerId, request.invId))
            is ClientCommand.Sell -> respond(world.sell(playerId, request.invId))
            is ClientCommand.Drop -> respond(world.drop(playerId, request.invId))
            is ClientCommand.Leave -> {
                if (!world.leave(playerId)) return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok("OK")
            }
        }
    }

    /** Сделка с предметом: успех отдаёт снимок, отказ — текст причины с кодом 400. */
    private fun respond(outcome: GameWorld.Outcome): ResponseEntity<String> = when (outcome) {
        is GameWorld.Outcome.Ok -> ResponseEntity.ok(GameProtocol.encodeSnapshot(outcome.snapshot))
        is GameWorld.Outcome.Refused -> ResponseEntity.badRequest().body(outcome.reason)
    }
}
