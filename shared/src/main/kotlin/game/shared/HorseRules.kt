package game.shared

import kotlin.math.abs
import kotlin.math.hypot

data class HorseSpawn(
    val id: Long,
    val name: String,
    val x: Float,
    val z: Float,
    val yaw: Float,
    val coat: Int,
)

data class HorseSnapshot(
    val id: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val riderId: Long = 0L,
    val galloping: Boolean = false,
)

/** Общие для одиночной и сетевой игры повадки верховой лошади. */
object HorseRules {
    const val TROT_SPEED = 4.6f
    const val GALLOP_SPEED = 8.8f
    const val REVERSE_SPEED = 1.7f
    const val GALLOP_MIN_SPEED = 5.4f
    const val TROT_ACCELERATION = 7f
    const val GALLOP_ACCELERATION = 5.5f
    const val DECELERATION = 9f
    const val TURN_SPEED = 2.1f
    const val JUMP_FORCE = 8.6f
    const val MOUNT_RANGE = 3.2f
    const val DISMOUNT_DISTANCE = 1.2f
    /** Насколько модель всадника поднята над крупом: седло выше человеческого шага. */
    const val RIDER_LIFT = 1.14f

    val spawns = listOf(
        HorseSpawn(1L, "Буран", 9.7f, 11.1f, 1.9208f, 0x814D2A),
        HorseSpawn(2L, "Вьюга", 10.5f, 18.3f, 1.0208f, 0x2D2C33),
    )

    fun spawn(id: Long): HorseSpawn? = spawns.firstOrNull { it.id == id }

    fun maxHorizontalSpeed(galloping: Boolean): Float = if (galloping) GALLOP_SPEED else TROT_SPEED

    fun inMountReach(dx: Float, dy: Float, dz: Float): Boolean =
        dx * dx + dz * dz <= MOUNT_RANGE * MOUNT_RANGE && abs(dy) <= 2.6f

    fun nearestSpawn(x: Float, z: Float): HorseSpawn =
        spawns.minBy { (it.x - x) * (it.x - x) + (it.z - z) * (it.z - z) }

    /**
     * Ищет свободное место рядом с лошадью для спешивания: сначала бока, затем
     * зад и перед. Сервер и одиночная игра пользуются одним расчётом.
     */
    fun dismountPoint(horseX: Float, horseZ: Float, yaw: Float): Triple<Float, Float, Float> {
        for (offset in listOf(90f, -90f, 180f, 0f, 135f, -135f, 45f, -45f)) {
            val angle = yaw + Math.toRadians(offset.toDouble()).toFloat()
            val x = (horseX + kotlin.math.sin(angle) * DISMOUNT_DISTANCE)
                .coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
            val z = (horseZ - kotlin.math.cos(angle) * DISMOUNT_DISTANCE)
                .coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
            val y = maxOf(Terrain.walkingHeight(x, z), Terrain.height(horseX, horseZ))
            if (!WorldCollision.blocked(x, y, z)) return Triple(x, y, z)
        }
        val y = Terrain.walkingHeight(horseX, horseZ)
        return Triple(horseX, y, horseZ)
    }

    /** Годится для HUD и тестов: насколько всадник быстрее пешего хода. */
    fun speedRatio(galloping: Boolean): Float =
        maxHorizontalSpeed(galloping) / WorldCollision.WALK_SPEED
}
