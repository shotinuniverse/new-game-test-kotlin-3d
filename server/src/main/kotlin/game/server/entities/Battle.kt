package game.server.entities

import java.time.ZonedDateTime

data class Battle(
    val id: Long = 0,
    val attackerId: Long,
    val defenderId: Long,
    val winnerId: Long? = null,
    val result: String,
    val damageDealt: Int = 0,
    val damageTaken: Int = 0,
    val createdAt: ZonedDateTime = ZonedDateTime.now(),
)
