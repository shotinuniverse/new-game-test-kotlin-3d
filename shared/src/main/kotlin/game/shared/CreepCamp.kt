package game.shared

/** Each slot owns one persistent entity, including while it waits to respawn. */
object CreepCamp {
    const val X = -33f
    const val Z = -16f
    const val HP = 80
    const val RESPAWN_SECONDS = 20
    const val CAPACITY = 3
    data class Spawn(val id: Long, val x: Float, val z: Float)
    val slots = listOf(
        Spawn(1000L, X + 2f, Z),
        Spawn(1003L, X, Z - 2.4f),
        Spawn(1004L, X, Z + 2.4f),
    ).also { require(it.size <= CAPACITY && it.distinctBy(Spawn::id).size == it.size) }

    fun radius(x: Float, z: Float) = kotlin.math.hypot(x-X, z-Z)
}
