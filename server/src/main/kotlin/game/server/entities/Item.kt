package game.server.entities

import java.time.ZonedDateTime

data class Item(
    val id: Long = 0,
    val name: String,
    val type: String,
    val description: String? = null,
    val statsJson: String = "{}",
    val price: Int = 0,
    val createdAt: ZonedDateTime = ZonedDateTime.now(),
)
