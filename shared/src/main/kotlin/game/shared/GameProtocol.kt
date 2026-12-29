package game.shared

object GameProtocol {
    const val PATH = "/game"
    const val VERSION = 12
    const val TRADE_KEY_HEADER = "X-Game-Trade-Key"
    fun validTradeKey(value: String): Boolean = TRADE_KEY.matches(value)
    private val TRADE_KEY = Regex("[A-Za-z0-9_-]{8,48}")

    const val COMBAT_ACK_HEADER = "X-Game-Combat-Ack"
    const val COMBAT_STREAM_HEADER = "X-Game-Combat-Stream"
    const val VERSION_HEADER = "X-Game-Protocol"

    /** Заголовок с секретом сессии. Без него команда от имени игрока не выполняется. */
    const val SESSION_HEADER = "X-Game-Session"

    const val PROTOCOL_PATH = "/protocol"

    fun protocolBody(): String = VERSION.toString()

    fun protocolMatches(header: String?): Boolean = header?.toIntOrNull() == VERSION

    fun joinRequest(playerId: Long = 0): String =
        if (playerId == 0L) "JOIN" else "JOIN $playerId"

    fun registerRequest(username: String, password: String, displayName: String): String =
        "REGISTER\n" + KeyValues.encode(mapOf("username" to username, "password" to password, "displayName" to displayName))

    fun loginRequest(username: String, password: String): String =
        "LOGIN\n" + KeyValues.encode(mapOf("username" to username, "password" to password))

    fun moveRequest(playerId: Long, forward: Int, strafe: Int, turn: Int): String {
        require(forward in -1..1 && strafe in -1..1 && turn in -1..1) {
            "Move axes must be -1, 0, or 1"
        }
        return "MOVE $playerId $forward $strafe $turn"
    }

    /**
     * Желаемое положение. Сервер принимает только ту часть шага, которую игрок
     * успевает пройти без пересечения препятствий.
     */
    fun poseRequest(
        playerId: Long, x: Float, y: Float, z: Float, yaw: Float,
        respawnCount: Int? = null, blocking: Boolean = false, sprinting: Boolean = false,
        crouching: Boolean = false, galloping: Boolean = false,
    ): String {
        val head = "POSE $playerId ${CommandCodec.format(x)} ${CommandCodec.format(y)} ${CommandCodec.format(z)} ${CommandCodec.format(yaw)}"
        if (!blocking && !sprinting && !crouching && !galloping) {
            return head + (respawnCount?.let { " $it" } ?: "")
        }
        val flags = listOfNotNull(
            if (blocking) "BLOCK" else null,
            if (sprinting) "SPRINT" else null,
            if (crouching) "CROUCH" else null,
            if (galloping) "GALLOP" else null,
        ).joinToString("+")
        return "$head ${respawnCount ?: 0} $flags"
    }

    fun rideRequest(playerId: Long, horseId: Long): String = "RIDE $playerId $horseId"

    fun raiseAttributeRequest(playerId: Long, attribute: Attribute, target: Int): String =
        "ATTRIBUTE $playerId ${attribute.name} $target"

    fun leaveRequest(playerId: Long): String = "LEAVE $playerId"

    fun snapshotRequest(playerId: Long): String = "SNAPSHOT $playerId"

    fun swordWindupRequest(playerId: Long, respawnCount: Int, stage: Int = 1, linked: Boolean = false): String =
        "SWORD_WINDUP $playerId $respawnCount $stage ${if (linked) 1 else 0}"
    fun swordLinkRequest(playerId: Long, respawnCount: Int): String = "SWORD_LINK $playerId $respawnCount"

    fun dodgeRequest(playerId: Long, respawnCount: Int, forward: Int = 0, strafe: Int = 0): String {
        require(forward in -1..1 && strafe in -1..1) { "Dodge axes must be -1, 0, or 1" }
        return "DODGE $playerId $respawnCount $forward $strafe"
    }
    fun stanceRequest(playerId: Long, respawnCount: Int, stance: CombatStance): String =
        "STANCE $playerId $respawnCount ${stance.name}"

    fun buyRequest(playerId: Long, itemId: Long, requestKey: String? = null): String =
        if (requestKey == null) "BUY $playerId $itemId" else "BUY $playerId $itemId $requestKey"

    fun useRequest(playerId: Long, invId: Long): String = "USE $playerId $invId"

    fun sellRequest(playerId: Long, invId: Long): String = "SELL $playerId $invId"

    fun dropRequest(playerId: Long, invId: Long): String = "DROP $playerId $invId"

    fun repairRequest(playerId: Long, invId: Long): String = "REPAIR $playerId $invId"

    fun repairGearRequest(playerId: Long, weapon: Weapon): String =
        "REPAIR $playerId ${weapon.name}"

    fun equipRequest(id: Long, weapon: Weapon) = "EQUIP $id ${weapon.name}"
    fun equipItemRequest(playerId: Long, invId: Long): String = "EQUIP_ITEM $playerId $invId"
    fun reloadRequest(id: Long) = "RELOAD $id"
    fun fireRequest(id: Long, pitch: Float) = "FIRE $id ${CommandCodec.format(pitch)}"

    fun attackRequest(playerId: Long, targetId: Long? = null): String =
        if (targetId != null) "ATTACK $playerId $targetId" else "ATTACK $playerId"

    fun interactRequest(playerId: Long, targetId: Long): String = "INTERACT $playerId $targetId"

    fun parseRequest(message: String): ClientCommand? = CommandCodec.parseRequest(message)
    fun encodeSnapshot(snapshot: WorldSnapshot): String = SnapshotCodec.encode(snapshot)
    fun parseSnapshot(message: String): WorldSnapshot = SnapshotCodec.decode(message)
}
