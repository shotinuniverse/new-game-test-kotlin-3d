package game.shared

import java.util.Locale

data class PlayerSnapshot(
    val id: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val hp: Int = 100,
    val maxHp: Int = 100,
    val gold: Int = 0,
    val xp: Int = 0,
    val isDead: Boolean = false,
    val respawnTimer: Float = 0f,
    val level: Int = 1,
)

data class EntitySnapshot(
    val id: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val type: String,
    val hp: Int,
    val maxHp: Int,
    val isDead: Boolean = false,
)

/**
 * Товар в лавке: строка каталога из базы. Эффекты клиент и сервер выводят из типа —
 * см. game.shared.GameItems. Торговец покупает обратно за половину цены.
 */
data class ShopEntry(val itemId: Long, val type: String, val name: String, val price: Int) {
    val sellPrice: Int get() = GameItems.sellPrice(price)
}

/** Предмет в инвентаре игрока: строка инвентаря в базе и id товара из каталога. */
data class InventoryEntry(val invId: Long, val itemId: Long)

data class WorldSnapshot(
    val selfId: Long,
    val players: List<PlayerSnapshot>,
    val entities: List<EntitySnapshot> = emptyList(),
    val shop: List<ShopEntry> = emptyList(),
    val inventory: List<InventoryEntry> = emptyList(),
)

sealed class ClientCommand {
    /** Вход в мир; playerId=0 — создаётся новый игрок, иначе прогресс загружается из БД. */
    data class Join(val playerId: Long = 0) : ClientCommand()
    data class Register(
        val username: String,
        val password: String,
        val displayName: String,
    ) : ClientCommand()
    data class Login(
        val username: String,
        val password: String,
    ) : ClientCommand()
    data class Move(val playerId: Long, val forward: Int, val strafe: Int, val turn: Int) : ClientCommand()
    data class Pose(val playerId: Long, val x: Float, val y: Float, val z: Float, val yaw: Float) : ClientCommand()
    data class Snapshot(val playerId: Long) : ClientCommand()
    /** Итог боя: его весь считает клиент (крипы и награды локальны) и сообщает серверу. */
    data class State(val playerId: Long, val hp: Int, val gold: Int, val xp: Int) : ClientCommand()
    /** Купить товар у торговца. */
    data class Buy(val playerId: Long, val itemId: Long) : ClientCommand()
    /** Использовать предмет из инвентаря (эффект применяет клиент, сервер убирает строку). */
    data class Use(val playerId: Long, val invId: Long) : ClientCommand()
    /** Продать предмет торговцу за половину цены. */
    data class Sell(val playerId: Long, val invId: Long) : ClientCommand()
    /** Выбросить предмет без возврата золота. */
    data class Drop(val playerId: Long, val invId: Long) : ClientCommand()
    data class Attack(val playerId: Long, val targetId: Long? = null) : ClientCommand()
    data class Leave(val playerId: Long) : ClientCommand()
}

object GameProtocol {
    const val PATH = "/game"

    fun joinRequest(playerId: Long = 0): String =
        if (playerId == 0L) "JOIN" else "JOIN $playerId"

    fun registerRequest(username: String, password: String, displayName: String): String =
        "REGISTER $username $displayName"

    fun loginRequest(username: String, password: String): String =
        "LOGIN $username $password"

    fun moveRequest(playerId: Long, forward: Int, strafe: Int, turn: Int): String {
        require(forward in -1..1 && strafe in -1..1 && turn in -1..1) {
            "Move axes must be -1, 0, or 1"
        }
        return "MOVE $playerId $forward $strafe $turn"
    }

    /** Итоговое положение игрока: его физику считает клиент (коллизии, прыжок), сервер её запоминает. */
    fun poseRequest(playerId: Long, x: Float, y: Float, z: Float, yaw: Float): String =
        "POSE $playerId ${format(x)} ${format(y)} ${format(z)} ${format(yaw)}"

    fun leaveRequest(playerId: Long): String = "LEAVE $playerId"

    fun snapshotRequest(playerId: Long): String = "SNAPSHOT $playerId"

    fun stateRequest(playerId: Long, hp: Int, gold: Int, xp: Int): String =
        "STATE $playerId $hp $gold $xp"

    fun buyRequest(playerId: Long, itemId: Long): String = "BUY $playerId $itemId"

    fun useRequest(playerId: Long, invId: Long): String = "USE $playerId $invId"

    fun sellRequest(playerId: Long, invId: Long): String = "SELL $playerId $invId"

    fun dropRequest(playerId: Long, invId: Long): String = "DROP $playerId $invId"

    fun attackRequest(playerId: Long, targetId: Long? = null): String =
        if (targetId != null) "ATTACK $playerId $targetId" else "ATTACK $playerId"

    fun parseRequest(message: String): ClientCommand? {
        val parts = message.trim().split(' ')
        return when (parts.firstOrNull()) {
            "JOIN" -> when (parts.size) {
                1 -> ClientCommand.Join()
                2 -> parts[1].toLongOrNull()?.let { ClientCommand.Join(it) }
                else -> null
            }
            "REGISTER" -> parseRegister(parts)
            "LOGIN" -> parseLogin(parts)
            "MOVE" -> parseMove(parts)
            "POSE" -> parsePose(parts)
            "SNAPSHOT" -> {
                if (parts.size != 2) return null
                ClientCommand.Snapshot(parts[1].toLongOrNull() ?: return null)
            }
            "STATE" -> parseState(parts)
            "BUY" -> twoIds(parts) { id, arg -> ClientCommand.Buy(id, arg) }
            "USE" -> twoIds(parts) { id, arg -> ClientCommand.Use(id, arg) }
            "SELL" -> twoIds(parts) { id, arg -> ClientCommand.Sell(id, arg) }
            "DROP" -> twoIds(parts) { id, arg -> ClientCommand.Drop(id, arg) }
            "ATTACK" -> parseAttack(parts)
            "LEAVE" -> {
                if (parts.size != 2) return null
                ClientCommand.Leave(parts[1].toLongOrNull() ?: return null)
            }
            else -> null
        }
    }

    private fun parseRegister(parts: List<String>): ClientCommand.Register? {
        if (parts.size != 3) return null
        return ClientCommand.Register(parts[1], "", parts[2])
    }

    private fun parseLogin(parts: List<String>): ClientCommand.Login? {
        if (parts.size != 3) return null
        return ClientCommand.Login(parts[1], parts[2])
    }

    fun encodeSnapshot(snapshot: WorldSnapshot): String = buildString {
        append(snapshot.selfId)
        for (player in snapshot.players) {
            append('\n')
            append(player.id)
            append(' ')
            append(format(player.x))
            append(' ')
            append(format(player.y))
            append(' ')
            append(format(player.z))
            append(' ')
            append(format(player.yaw))
            append(' ')
            append(player.hp)
            append(' ')
            append(player.maxHp)
            append(' ')
            append(player.gold)
            append(' ')
            append(player.xp)
            append(' ')
            append(if (player.isDead) "1" else "0")
            if (player.isDead) {
                append(' ')
                append(format(player.respawnTimer))
            }
            // Уровень — всегда последнее поле: парсер, который о нём не знает, его не читает
            append(' ')
            append(player.level)
        }
        for (entity in snapshot.entities) {
            append('\n')
            append("E")
            append(' ')
            append(entity.id)
            append(' ')
            append(format(entity.x))
            append(' ')
            append(format(entity.y))
            append(' ')
            append(format(entity.z))
            append(' ')
            append(format(entity.yaw))
            append(' ')
            append(entity.type)
            append(' ')
            append(entity.hp)
            append(' ')
            append(entity.maxHp)
            append(' ')
            append(if (entity.isDead) "1" else "0")
        }
        // Каталог лавки и инвентарь этого игрока
        for (item in snapshot.shop) {
            append('\n')
            // Имя — последнее поле: в нём могут быть пробелы
            append("S ")
            append(item.itemId)
            append(' ')
            append(item.price)
            append(' ')
            append(item.type)
            append(' ')
            append(item.name)
        }
        for (entry in snapshot.inventory) {
            append('\n')
            append("I ")
            append(entry.invId)
            append(' ')
            append(entry.itemId)
        }
    }

    fun parseSnapshot(message: String): WorldSnapshot {
        val lines = message.trim().lines().filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "Empty snapshot" }
        val selfId = lines[0].toLongOrNull() ?: error("Snapshot id is not a number")
        val players = mutableListOf<PlayerSnapshot>()
        val entities = mutableListOf<EntitySnapshot>()
        val shop = mutableListOf<ShopEntry>()
        val inventory = mutableListOf<InventoryEntry>()
        for (line in lines.drop(1)) {
            val parts = line.split(' ')
            if (parts.firstOrNull() == "E") {
                // Entity line: E id x y z yaw type hp maxHp dead
                require(parts.size >= 9) { "Bad entity line: $line" }
                entities.add(
                    EntitySnapshot(
                        id = parts[1].toLong(),
                        x = parts[2].toFloat(),
                        y = parts[3].toFloat(),
                        z = parts[4].toFloat(),
                        yaw = parts[5].toFloat(),
                        type = parts[6],
                        hp = parts[7].toInt(),
                        maxHp = parts[8].toInt(),
                        isDead = parts.getOrNull(9) == "1",
                    )
                )
            } else if (parts.firstOrNull() == "S") {
                // Лавка: S itemId цена тип имя (имя может содержать пробелы)
                require(parts.size >= 5) { "Bad shop line: $line" }
                shop.add(
                    ShopEntry(
                        itemId = parts[1].toLong(),
                        type = parts[3],
                        name = parts.drop(4).joinToString(" "),
                        price = parts[2].toInt(),
                    )
                )
            } else if (parts.firstOrNull() == "I") {
                // Инвентарь: I строкаИнвентаря itemId
                require(parts.size >= 3) { "Bad inventory line: $line" }
                inventory.add(InventoryEntry(parts[1].toLong(), parts[2].toLong()))
            } else {
                // Player line: id x y z yaw [hp maxHp gold xp dead [respawnTimer] [level]]
                require(parts.size >= 5) { "Bad player line: $line" }
                val isDead = parts.getOrNull(9) == "1"
                players.add(
                    PlayerSnapshot(
                        id = parts[0].toLong(),
                        x = parts[1].toFloat(),
                        y = parts[2].toFloat(),
                        z = parts[3].toFloat(),
                        yaw = parts[4].toFloat(),
                        hp = parts.getOrNull(5)?.toInt() ?: 100,
                        maxHp = parts.getOrNull(6)?.toInt() ?: 100,
                        gold = parts.getOrNull(7)?.toInt() ?: 0,
                        xp = parts.getOrNull(8)?.toInt() ?: 0,
                        isDead = isDead,
                        respawnTimer = if (isDead) parts.getOrNull(10)?.toFloat() ?: 0f else 0f,
                        // У мёртвого игрока перед уровнем стоит таймер возрождения
                        level = parts.getOrNull(if (isDead) 11 else 10)?.toIntOrNull() ?: 1,
                    )
                )
            }
        }
        return WorldSnapshot(selfId, players, entities, shop, inventory)
    }

    private fun parseMove(parts: List<String>): ClientCommand.Move? {
        if (parts.size != 5) return null
        return ClientCommand.Move(
            playerId = parts[1].toLongOrNull() ?: return null,
            forward = axis(parts[2]) ?: return null,
            strafe = axis(parts[3]) ?: return null,
            turn = axis(parts[4]) ?: return null,
        )
    }

    private fun parsePose(parts: List<String>): ClientCommand.Pose? {
        if (parts.size != 6) return null
        return ClientCommand.Pose(
            playerId = parts[1].toLongOrNull() ?: return null,
            x = coordinate(parts[2]) ?: return null,
            y = coordinate(parts[3]) ?: return null,
            z = coordinate(parts[4]) ?: return null,
            yaw = coordinate(parts[5]) ?: return null,
        )
    }

    private fun parseState(parts: List<String>): ClientCommand.State? {
        if (parts.size != 5) return null
        return ClientCommand.State(
            playerId = parts[1].toLongOrNull() ?: return null,
            // Здоровье, золото и опыт отрицательными не бывают
            hp = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null,
            gold = parts[3].toIntOrNull()?.takeIf { it >= 0 } ?: return null,
            xp = parts[4].toIntOrNull()?.takeIf { it >= 0 } ?: return null,
        )
    }

    /** Команда вида `VERB <playerId> <id>`: идентификаторы должны быть числами. */
    private inline fun twoIds(parts: List<String>, build: (Long, Long) -> ClientCommand): ClientCommand? {
        if (parts.size != 3) return null
        val playerId = parts[1].toLongOrNull() ?: return null
        val arg = parts[2].toLongOrNull() ?: return null
        return build(playerId, arg)
    }

    private fun parseAttack(parts: List<String>): ClientCommand.Attack? {
        if (parts.size !in 2..3) return null
        return ClientCommand.Attack(
            playerId = parts[1].toLongOrNull() ?: return null,
            targetId = if (parts.size == 3) parts[2].toLongOrNull() else null,
        )
    }

    private fun axis(token: String): Int? = token.toIntOrNull()?.takeIf { it in -1..1 }

    // NaN и Infinity строкой парсятся, но позицией быть не могут
    private fun coordinate(token: String): Float? = token.toFloatOrNull()?.takeIf { it.isFinite() }

    private fun format(value: Float): String = String.format(Locale.US, "%.4f", value)
}
