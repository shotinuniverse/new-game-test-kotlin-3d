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
    data class Move(val playerId: Long, val forward: Int, val strafe: Int, val turn: Int) : ClientCommand()
    data class Leave(val playerId: Long) : ClientCommand()
}

object GameProtocol {
    const val PATH = "/game"

    fun joinRequest(): String = "JOIN"

    fun moveRequest(playerId: Long, forward: Int, strafe: Int, turn: Int): String {
        require(forward in -1..1 && strafe in -1..1 && turn in -1..1) {
            "Move axes must be -1, 0, or 1"
        }
        return "MOVE $playerId $forward $strafe $turn"
    }

    fun leaveRequest(playerId: Long): String = "LEAVE $playerId"

    fun parseRequest(message: String): ClientCommand? {
        val parts = message.trim().split(' ')
        return when (parts.firstOrNull()) {
            "JOIN" -> if (parts.size == 1) ClientCommand.Join else null
            "MOVE" -> parseMove(parts)
            "LEAVE" -> {
                if (parts.size != 2) return null
                ClientCommand.Leave(parts[1].toLongOrNull() ?: return null)
            }
            else -> null
        }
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

    private fun axis(token: String): Int? = token.toIntOrNull()?.takeIf { it in -1..1 }

    private fun format(value: Float): String = String.format(Locale.US, "%.4f", value)
}
