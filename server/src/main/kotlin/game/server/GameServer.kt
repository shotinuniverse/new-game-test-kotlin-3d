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
class GameController(private val world: GameWorld) {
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
        @RequestBody message: String,
    ): ResponseEntity<String> {
        if (!GameProtocol.protocolMatches(protocol)) {
            return protocolResponse(HttpStatus.UPGRADE_REQUIRED, "Protocol ${GameProtocol.VERSION} required")
        }
        val request = GameProtocol.parseRequest(message)
            ?: return protocolResponse(HttpStatus.BAD_REQUEST, "Bad command")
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
                } ?: return protocolResponse(HttpStatus.BAD_REQUEST, "Username taken")
                return withSession(player.sessionToken, "REGISTERED ${player.id}")
            }
            is ClientCommand.Login -> {
                val player = world.login(request.username, request.password)
                    ?: return protocolResponse(HttpStatus.BAD_REQUEST, "Invalid credentials")
                return withSession(player.sessionToken, "LOGGED ${player.id}")
            }
            else -> Unit
        }
        // Каталог и сундук читаются до замка: симуляция не ждёт базу.
        world.preloadPersistent()
        if (request is ClientCommand.Join) {
            world.locked { world.updateWorld() }
            world.awaitJoinPersistence(request.playerId, secret)
            return when (val joined = world.join(request.playerId, secret)) {
                is GameWorld.JoinResult.Ok -> {
                    world.requestPersistence()
                    withSession(joined.token, GameProtocol.encodeSnapshot(joined.snapshot))
                }
                GameWorld.JoinResult.Unknown -> protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player")
                GameWorld.JoinResult.Unauthorized -> protocolResponse(HttpStatus.UNAUTHORIZED, "Session is not valid")
                GameWorld.JoinResult.Conflict -> protocolResponse(HttpStatus.CONFLICT, "Player is already connected")
            }
        }
        val key = (request as? ClientCommand.Buy)?.requestKey
        val handled = if (request is ClientCommand.Buy && key != null) {
            world.withPurchaseReplay(request.playerId, key) { applyCommand(request, secret, it) }
        } else {
            applyCommand(request, secret, buyReplay = false)
        }
        world.requestPersistence()
        return when (handled) {
            is Handled.Raw -> handled.response
            is Handled.Snapshot -> {
                // Предмет в ответе должен получить настоящий id: клиент сразу шлёт USE/SELL/DROP
                if (request is ClientCommand.Buy || request is ClientCommand.Use ||
                    request is ClientCommand.Sell || request is ClientCommand.Drop ||
                    request is ClientCommand.Repair
                ) {
                    world.awaitPersistence((request as ClientCommand.OfPlayer).playerId)
                }
                world.locked {
                    protocolResponse(HttpStatus.OK, GameProtocol.encodeSnapshot(world.snapshot(handled.playerId)))
                }
            }
        }
    }

    // Команды и тик делят замок мира.
    private fun applyCommand(request: ClientCommand, secret: String?, buyReplay: Boolean): Handled =
        world.locked {
            val actor = request.actorId()
            world.noteActivity(secret, actor)
            world.updateWorld()
            if (actor != null && world.heldByOther(secret, actor)) {
                return@locked Handled.Raw(protocolResponse(HttpStatus.UNAUTHORIZED, "Session is not valid"))
            }
            when (request) {
                is ClientCommand.Join -> error("Join is handled before the world lock")
                is ClientCommand.Move -> {
                    world.move(request.playerId, request.forward, request.strafe, request.turn)
                        ?: return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Pose -> {
                    world.setPose(
                        request.playerId, request.x, request.y, request.z, request.yaw, request.respawnCount,
                        request.blocking, request.sprinting, request.crouching, request.galloping,
                    )
                        ?: return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Ride -> outcome(
                    request.playerId, world.ride(request.playerId, request.horseId),
                )
                is ClientCommand.Dodge -> {
                    world.dodge(request.playerId, request.respawnCount, request.forward, request.strafe)
                        ?: return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Stance -> outcome(
                    request.playerId, world.setStance(request.playerId, request.respawnCount, request.stance),
                )
                is ClientCommand.Snapshot -> {
                    world.refresh(request.playerId)
                        ?: return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Attack -> {
                    val ok = world.attack(request.playerId, request.targetId)
                    if (!ok) return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Attack failed"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.SwordWindup -> {
                    if (!world.swordWindup(request.playerId, request.respawnCount, request.stage, request.linked))
                        return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Sword windup refused"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.SwordLink -> {
                    if (!world.swordLink(request.playerId, request.respawnCount))
                        return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Sword link refused"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.RaiseAttribute -> outcome(request.playerId, world.raiseAttribute(request.playerId, request.attribute, request.target))
                is ClientCommand.Dress -> outcome(request.playerId, world.dress(request.playerId, request.wardrobe))
                is ClientCommand.Equip -> outcome(request.playerId, world.equip(request.playerId, request.weapon))
                is ClientCommand.Reload -> outcome(request.playerId, world.reload(request.playerId))
                is ClientCommand.Fire -> outcome(request.playerId, world.fire(request.playerId, request.pitch))
                is ClientCommand.Interact -> outcome(request.playerId, world.interact(request.playerId, request.targetId))
                is ClientCommand.Buy -> if (buyReplay) {
                    world.refresh(request.playerId)
                        ?: return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                } else outcome(request.playerId, world.buy(request.playerId, request.itemId, request.requestKey))
                is ClientCommand.Use -> outcome(request.playerId, world.use(request.playerId, request.invId))
                is ClientCommand.Sell -> outcome(request.playerId, world.sell(request.playerId, request.invId))
                is ClientCommand.Drop -> outcome(request.playerId, world.drop(request.playerId, request.invId))
                is ClientCommand.Repair -> outcome(
                    request.playerId, world.repair(request.playerId, request.invId, request.weapon),
                )
                is ClientCommand.Leave -> {
                    if (!world.leave(request.playerId)) {
                        return@locked Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, "Unknown player"))
                    }
                    Handled.Raw(protocolResponse(HttpStatus.OK, "OK"))
                }
                // Вход и регистрация разобраны выше, до замка мира
                is ClientCommand.Register, is ClientCommand.Login ->
                    error("Account commands never reach the world lock")
            }
        }

    private fun withSession(token: String?, body: String): ResponseEntity<String> {
        val response = ResponseEntity.ok().header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
        if (token != null) response.header(GameProtocol.SESSION_HEADER, token)
        return response.body(body)
    }

    private fun protocolResponse(status: HttpStatus, body: String): ResponseEntity<String> =
        ResponseEntity.status(status)
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
            .body(body)

    private fun ClientCommand.actorId(): Long? = when (this) {
        is ClientCommand.OfPlayer -> playerId
        is ClientCommand.Join, is ClientCommand.Register, is ClientCommand.Login -> null
    }

    /** Сделка с предметом: успех отдаёт снимок, отказ — текст причины с кодом 400. */
    private fun outcome(playerId: Long, outcome: GameWorld.Outcome): Handled = when (outcome) {
        is GameWorld.Outcome.Ok -> Handled.Snapshot(playerId)
        is GameWorld.Outcome.Refused -> Handled.Raw(protocolResponse(HttpStatus.BAD_REQUEST, outcome.reason))
    }

    private sealed interface Handled {
        data class Snapshot(val playerId: Long) : Handled
        data class Raw(val response: ResponseEntity<String>) : Handled
    }
}
