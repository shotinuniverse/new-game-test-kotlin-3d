package game.server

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
class GameController {
    @PostMapping(
        path = [GameProtocol.PATH],
        consumes = [MediaType.TEXT_PLAIN_VALUE],
        produces = [MediaType.TEXT_PLAIN_VALUE],
    )
    fun greet(@RequestBody message: String): ResponseEntity<String> {
        if (message != GameProtocol.HELLO) {
            return ResponseEntity.badRequest().body("Expected ${GameProtocol.HELLO}")
        }
        return ResponseEntity.ok(GameProtocol.WELCOME)
    }
}
