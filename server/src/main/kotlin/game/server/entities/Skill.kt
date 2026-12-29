package game.server.entities

import java.time.ZonedDateTime

data class Skill(
    val id: Long = 0,
    val name: String,
    val description: String? = null,
    val damageFormula: String? = null,
    val manaCost: Int = 0,
    val cooldown: Int = 0,
    val createdAt: ZonedDateTime = ZonedDateTime.now(),
)
