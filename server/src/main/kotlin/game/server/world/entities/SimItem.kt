package game.server.world.entities

import game.shared.Durability

internal class SimItem(
    var id: Long,
    val itemId: Long,
    val type: String,
    var durability: Int = Durability.MAX,
    var loaded: Boolean = true,
)
