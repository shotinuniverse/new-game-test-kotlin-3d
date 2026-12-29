package game.server.entities

import java.time.ZonedDateTime

data class MovementLog(
    val id: Long = 0,
    val playerId: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float = 0f,
    val createdAt: ZonedDateTime = ZonedDateTime.now(),
)
