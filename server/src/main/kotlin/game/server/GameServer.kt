package game.server

import game.shared.ClientCommand
import game.shared.GameProtocol
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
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
    // Запросы меняют общий мир и должны завершать транзакцию по очереди.
    @Synchronized
    fun command(@RequestBody message: String): ResponseEntity<String> {
        val request = GameProtocol.parseRequest(message)
            ?: return ResponseEntity.badRequest().body("Bad command")
        return when (request) {
            is ClientCommand.Join -> {
                if (world.isJoined(request.playerId)) {
                    return ResponseEntity.status(409).body("Player is already connected")
                }
                val snapshot = world.join(request.playerId)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Register -> {
                val player = world.register(request.username, "hashed_${request.password}", request.displayName)
                    ?: return ResponseEntity.badRequest().body("Username taken")
                ResponseEntity.ok("REGISTERED ${player.id}")
            }
            is ClientCommand.Login -> {
                val player = world.login(request.username)
                    ?: return ResponseEntity.badRequest().body("Invalid credentials")
                ResponseEntity.ok("LOGGED ${player.id}")
            }
            is ClientCommand.Move -> {
                val snapshot = world.move(request.playerId, request.forward, request.strafe, request.turn)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Pose -> {
                val snapshot = world.setPose(request.playerId, request.x, request.y, request.z, request.yaw)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Snapshot -> {
                val snapshot = world.refresh(request.playerId)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Attack -> {
                val ok = world.attack(request.playerId, request.targetId)
                if (!ok) return ResponseEntity.badRequest().body("Attack failed")
                val snapshot = world.snapshot(request.playerId)
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.State -> {
                val snapshot = world.setState(request.playerId, request.hp, request.gold, request.xp)
                    ?: return ResponseEntity.badRequest().body("Unknown player")
                ResponseEntity.ok(GameProtocol.encodeSnapshot(snapshot))
            }
            is ClientCommand.Buy -> respond(world.buy(request.playerId, request.itemId))
            is ClientCommand.Use -> respond(world.use(request.playerId, request.invId))
            is ClientCommand.Sell -> respond(world.sell(request.playerId, request.invId))
            is ClientCommand.Drop -> respond(world.drop(request.playerId, request.invId))
            is ClientCommand.Leave -> {
                if (!world.leave(request.playerId)) {
                    return ResponseEntity.badRequest().body("Unknown player")
                }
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
