package game.server

import game.server.auth.Accounts
import game.shared.ClientCommand
import game.shared.WorldSnapshot
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class GameService(private val world: GameWorld) {
    sealed interface Reply {
        data class Text(val status: HttpStatus, val body: String, val token: String? = null) : Reply
        data class Snapshot(val snapshot: WorldSnapshot, val token: String? = null) : Reply
    }

    fun command(request: ClientCommand, secret: String?, combatStream: String?, acknowledgedEvent: Long, tradeKey: String? = null, overview: Boolean = false): Reply {
        val result = execute(request, secret, tradeKey)
        val reply = if (overview && result is Reply.Snapshot && request is ClientCommand.OfPlayer)
            result.copy(snapshot=result.snapshot.copy(cityOverview=world.cityOverview())) else result
        if (reply !is Reply.Snapshot || combatStream != reply.snapshot.combatStream || acknowledgedEvent == 0L) return reply
        return reply.copy(snapshot = reply.snapshot.copy(combat = reply.snapshot.combat.filter { it.id > acknowledgedEvent }))
    }

    private fun execute(request: ClientCommand, secret: String?, tradeKey: String?): Reply {
        // Хэширование пароля — сотни миллисекунд процессора: под замком мира его не считают,
        // иначе каждый вход задерживал бы тик и команды остальных игроков
        try {
            when (request) {
                is ClientCommand.Register -> {
                    val registered = world.accounts.register(request.username, request.password, request.displayName)
                    return Reply.Text(HttpStatus.OK, "REGISTERED ${registered.playerId}", registered.token)
                }
                is ClientCommand.Login -> {
                    val logged = world.accounts.login(request.username, request.password)
                    return Reply.Text(HttpStatus.OK, "LOGGED ${logged.playerId}", logged.token)
                }
                else -> Unit
            }
        } catch (rejected: Accounts.Rejected) {
            return Reply.Text(HttpStatus.valueOf(rejected.status), rejected.message.orEmpty())
        }
        // Каталог и сундук читаются до замка: симуляция не ждёт базу.
        world.preloadPersistent()
        if (request is ClientCommand.Join) {
            world.locked { world.updateWorld() }
            world.awaitJoinPersistence(request.playerId, secret)
            return when (val joined = world.join(request.playerId, secret)) {
                is GameWorld.JoinResult.Ok -> {
                    world.requestPersistence()
                    Reply.Snapshot(joined.snapshot, joined.token)
                }
                GameWorld.JoinResult.Unknown -> Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player")
                GameWorld.JoinResult.Unauthorized -> Reply.Text(HttpStatus.UNAUTHORIZED, "Session is not valid")
                GameWorld.JoinResult.Conflict -> Reply.Text(HttpStatus.CONFLICT, "Player is already connected")
            }
        }
        // Keep header keys separate from the existing BUY keys in the same journal.
        val operation = when (request) {
            is ClientCommand.Use -> "use"
            is ClientCommand.Sell -> "sell"
            is ClientCommand.Drop -> "drop"
            is ClientCommand.Repair -> "repair"
            is ClientCommand.Interact -> "interact"
            is ClientCommand.EquipItem -> "equipitem"
            else -> null
        }
        val inventoryKey = if (operation != null && tradeKey != null) "$operation:$tradeKey" else null
        val key = (request as? ClientCommand.Buy)?.requestKey ?: inventoryKey
        val handled = if (key != null && request is ClientCommand.OfPlayer) {
            world.withPurchaseReplay(request.playerId, key) { replay ->
                world.locked {
                    val result = applyCommand(request, secret, replay)
                    if (inventoryKey != null && !replay && result is Handled.Snapshot) {
                        world.recordInventoryTrade(request.playerId, inventoryKey)
                    }
                    result
                }
            }
        } else {
            applyCommand(request, secret, tradeReplay = false)
        }
        world.requestPersistence()
        return when (handled) {
            is Handled.Raw -> {
                if (request is ClientCommand.Leave) world.awaitPersistence(request.playerId)
                handled.response
            }
            is Handled.Snapshot -> {
                // Предмет в ответе должен получить настоящий id: клиент сразу шлёт USE/SELL/DROP.
                // Награда, одежда, атрибут и экипировка тоже ждут запись: иначе HTTP 200 не значит сохранение.
                if (request is ClientCommand.Buy || request is ClientCommand.Use ||
                    request is ClientCommand.Sell || request is ClientCommand.Drop ||
                    request is ClientCommand.Repair || request is ClientCommand.RaiseAttribute ||
                    request is ClientCommand.Dress || request is ClientCommand.Equip ||
                    request is ClientCommand.EquipItem || request is ClientCommand.Interact
                ) {
                    world.awaitPersistence((request as ClientCommand.OfPlayer).playerId)
                }
                world.locked {
                    val frame = world.snapshot(handled.playerId)
                    if (frame.players.none { it.id == handled.playerId }) Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player")
                    else Reply.Snapshot(frame)
                }
            }
        }
    }

    // Команды и тик делят замок мира.
    private fun applyCommand(request: ClientCommand, secret: String?, tradeReplay: Boolean): Handled =
        world.locked {
            val actor = request.actorId()
            world.noteActivity(secret, actor)
            world.updateWorld()
            if (actor != null && world.heldByOther(secret, actor)) {
                return@locked Handled.Raw(Reply.Text(HttpStatus.UNAUTHORIZED, "Session is not valid"))
            }
            if (tradeReplay && actor != null) {
                if (world.refresh(actor) == null) return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player"))
                return@locked Handled.Snapshot(actor)
            }
            when (request) {
                is ClientCommand.Join -> error("Join is handled before the world lock")
                is ClientCommand.Move -> {
                    world.move(request.playerId, request.forward, request.strafe, request.turn)
                        ?: return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Pose -> {
                    world.setPose(
                        request.playerId, request.x, request.y, request.z, request.yaw, request.respawnCount,
                        request.blocking, request.sprinting, request.crouching, request.galloping,
                    )
                        ?: return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Ride -> outcome(
                    request.playerId, world.ride(request.playerId, request.horseId),
                )
                is ClientCommand.Dodge -> {
                    world.dodge(request.playerId, request.respawnCount, request.forward, request.strafe)
                        ?: return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Stance -> outcome(
                    request.playerId, world.setStance(request.playerId, request.respawnCount, request.stance),
                )
                is ClientCommand.Snapshot -> {
                    world.refresh(request.playerId)
                        ?: return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.Attack -> {
                    val ok = world.attack(request.playerId, request.targetId)
                    if (!ok) return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Attack failed"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.SwordWindup -> {
                    if (!world.swordWindup(request.playerId, request.respawnCount, request.stage, request.linked))
                        return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Sword windup refused"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.SwordLink -> {
                    if (!world.swordLink(request.playerId, request.respawnCount))
                        return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Sword link refused"))
                    Handled.Snapshot(request.playerId)
                }
                is ClientCommand.RaiseAttribute -> outcome(request.playerId, world.raiseAttribute(request.playerId, request.attribute, request.target))
                is ClientCommand.Dress -> outcome(request.playerId, world.dress(request.playerId, request.wardrobe))
                is ClientCommand.Equip -> outcome(request.playerId, world.equip(request.playerId, request.weapon))
                is ClientCommand.EquipItem -> outcome(request.playerId, world.equipItem(request.playerId, request.invId))
                is ClientCommand.Reload -> outcome(request.playerId, world.reload(request.playerId))
                is ClientCommand.Fire -> outcome(request.playerId, world.fire(request.playerId, request.pitch))
                is ClientCommand.Interact -> outcome(request.playerId, world.interact(request.playerId, request.targetId))
                is ClientCommand.Buy -> outcome(request.playerId, world.buy(request.playerId, request.itemId, request.requestKey))
                is ClientCommand.Use -> outcome(request.playerId, world.use(request.playerId, request.invId))
                is ClientCommand.Sell -> outcome(request.playerId, world.sell(request.playerId, request.invId))
                is ClientCommand.Drop -> outcome(request.playerId, world.drop(request.playerId, request.invId))
                is ClientCommand.Repair -> outcome(request.playerId, world.repair(request.playerId, request.invId))
                is ClientCommand.Leave -> {
                    if (!world.leave(request.playerId) && !world.confirmDepartedLeave(request.playerId, secret)) {
                        return@locked Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, "Unknown player"))
                    }
                    Handled.Raw(Reply.Text(HttpStatus.OK, "OK"))
                }
                // Вход и регистрация разобраны выше, до замка мира
                is ClientCommand.Register, is ClientCommand.Login ->
                    error("Account commands never reach the world lock")
            }
        }

    private fun ClientCommand.actorId(): Long? = when (this) {
        is ClientCommand.OfPlayer -> playerId
        is ClientCommand.Join, is ClientCommand.Register, is ClientCommand.Login -> null
    }

    /** Сделка с предметом: успех отдаёт снимок, отказ — текст причины с кодом 400. */
    private fun outcome(playerId: Long, outcome: GameWorld.Outcome): Handled = when (outcome) {
        is GameWorld.Outcome.Ok -> Handled.Snapshot(playerId)
        is GameWorld.Outcome.Refused -> Handled.Raw(Reply.Text(HttpStatus.BAD_REQUEST, outcome.reason))
    }

    private sealed interface Handled {
        data class Snapshot(val playerId: Long) : Handled
        data class Raw(val response: Reply.Text) : Handled
    }
}
