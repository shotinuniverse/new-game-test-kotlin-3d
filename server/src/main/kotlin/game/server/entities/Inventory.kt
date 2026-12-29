package game.server.entities

import game.shared.Durability
import java.time.ZonedDateTime

data class Inventory(
    val id: Long = 0,
    val playerId: Long,
    val itemId: Long,
    val quantity: Int = 1,
    val slot: Int? = null,
    val durability: Int = Durability.MAX,
    val obtainedAt: ZonedDateTime = ZonedDateTime.now(),
)
