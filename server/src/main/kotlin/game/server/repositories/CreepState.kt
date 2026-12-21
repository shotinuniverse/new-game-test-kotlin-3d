package game.server.repositories

data class CreepState(
    val id: Long, val revision: Long, val hp: Int, val x: Float, val z: Float, val yaw: Float,
    val respawnAt: Long, val lootGold: Int, val looted: Boolean,
)
