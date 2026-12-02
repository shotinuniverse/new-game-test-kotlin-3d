package game.shared

import java.util.Locale

data class PlayerSnapshot(
    val id: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
)

data class WorldSnapshot(
    val selfId: Long,
    val players: List<PlayerSnapshot>,
)

sealed class ClientCommand {
    data object Join : ClientCommand()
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
    data class Leave(val playerId: Long) : ClientCommand()
}

object GameProtocol {
    const val PATH = "/game"

    fun joinRequest(): String = "JOIN"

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

    fun parseRequest(message: String): ClientCommand? {
        val parts = message.trim().split(' ')
        return when (parts.firstOrNull()) {
            "JOIN" -> if (parts.size == 1) ClientCommand.Join else null
            "REGISTER" -> parseRegister(parts)
            "LOGIN" -> parseLogin(parts)
            "MOVE" -> parseMove(parts)
            "POSE" -> parsePose(parts)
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
        }
    }

    fun parseSnapshot(message: String): WorldSnapshot {
        val lines = message.trim().lines().filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "Empty snapshot" }
        val selfId = lines[0].toLongOrNull() ?: error("Snapshot id is not a number")
        val players = lines.drop(1).map { line ->
            val parts = line.split(' ')
            require(parts.size == 5) { "Bad player line: $line" }
            PlayerSnapshot(
                id = parts[0].toLong(),
                x = parts[1].toFloat(),
                y = parts[2].toFloat(),
                z = parts[3].toFloat(),
                yaw = parts[4].toFloat(),
            )
        }
        return WorldSnapshot(selfId, players)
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

    private fun axis(token: String): Int? = token.toIntOrNull()?.takeIf { it in -1..1 }

    // NaN и Infinity строкой парсятся, но позицией быть не могут
    private fun coordinate(token: String): Float? = token.toFloatOrNull()?.takeIf { it.isFinite() }

    private fun format(value: Float): String = String.format(Locale.US, "%.4f", value)
}
