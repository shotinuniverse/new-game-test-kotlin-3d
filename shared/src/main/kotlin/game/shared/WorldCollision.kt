package game.shared

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Общие препятствия и предел шага. Клиент рисует те же коробки, сервер не даёт
 * встать внутрь них и не принимает положение дальше, чем игрок мог добежать.
 * Низ коробки — её y, x/z — центр. Тело игрока совпадает с [game.client.ModelRenderer].
 */
object WorldCollision {
    const val BODY_WIDTH = 0.5f
    const val BODY_HEIGHT = 1.4f
    const val BODY_DEPTH = 0.3f

    /** Скорость бега клиента: обычный шаг 6, со спринтом ×1.8. */
    const val WALK_SPEED = 6f
    const val SPRINT_MULTIPLIER = 1.8f
    const val MAX_HORIZONTAL_SPEED = WALK_SPEED * SPRINT_MULTIPLIER
    const val MAX_VERTICAL_SPEED = 12f

    /** Сколько секунд одного POSE можно «догнать», если пакет пришёл с опозданием. */
    const val POSE_BUDGET_SECONDS = 0.25f
    const val POSE_SLACK = 0.08f
    const val MAP_LIMIT = 30f

    data class Solid(
        val name: String,
        val x: Float,
        val y: Float,
        val z: Float,
        val width: Float,
        val height: Float,
        val depth: Float,
    ) {
        val minX: Float get() = x - width / 2f
        val maxX: Float get() = x + width / 2f
        val minY: Float get() = y
        val maxY: Float get() = y + height
        val minZ: Float get() = z - depth / 2f
        val maxZ: Float get() = z + depth / 2f
    }

    val CUBES = listOf(
        Solid("Тестовый куб", 3f, 0f, -3f, 1.5f, 1.5f, 1.5f),
        Solid("Маленький куб", -4f, 1.5f, -5f, 1f, 1f, 1f),
        Solid("Платформа", 3f, 0.8f, 3f, 0.8f, 0.8f, 0.8f),
    )
    val MERCHANT = Solid("Торговец", GameItems.MERCHANT_X, 0f, GameItems.MERCHANT_Z, 2.4f, 1f, 0.8f)
    val CHEST = Solid("Сундук", -5f, 0f, 0f, 1.2f, 0.65f, 0.8f)
    val obstacles = CUBES + MERCHANT + CHEST

    fun blocked(x: Float, y: Float, z: Float): Boolean {
        val minX = x - BODY_WIDTH / 2f
        val maxX = x + BODY_WIDTH / 2f
        val minY = y
        val maxY = y + BODY_HEIGHT
        val minZ = z - BODY_DEPTH / 2f
        val maxZ = z + BODY_DEPTH / 2f
        return obstacles.any { solid ->
            minX < solid.maxX && maxX > solid.minX &&
                minY < solid.maxY && maxY > solid.minY &&
                minZ < solid.maxZ && maxZ > solid.minZ
        }
    }

    /**
     * Ближайшая к запросу точка, до которой игрок успевает дойти за [elapsedSeconds]
     * и которая не оказывается внутри препятствия. Если отрезок пересекает стену,
     * возвращается последняя свободная точка на нём.
     */
    fun resolvePose(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
        elapsedSeconds: Float,
    ): Triple<Float, Float, Float> {
        val elapsed = elapsedSeconds.coerceIn(0f, POSE_BUDGET_SECONDS)
        val cappedX = toX.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val cappedY = toY.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val cappedZ = toZ.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val dx = cappedX - fromX
        val dy = cappedY - fromY
        val dz = cappedZ - fromZ
        val horizontal = sqrt(dx * dx + dz * dz)
        val maxHorizontal = MAX_HORIZONTAL_SPEED * elapsed + POSE_SLACK
        val maxVertical = MAX_VERTICAL_SPEED * elapsed + POSE_SLACK
        var scale = 1f
        if (horizontal > maxHorizontal && horizontal > 0f) scale = minOf(scale, maxHorizontal / horizontal)
        if (abs(dy) > maxVertical) scale = minOf(scale, maxVertical / abs(dy))
        val goalX = fromX + dx * scale
        val goalY = fromY + dy * scale
        val goalZ = fromZ + dz * scale
        if (blocked(fromX, fromY, fromZ)) {
            return if (blocked(goalX, goalY, goalZ)) {
                Triple(fromX, fromY, fromZ)
            } else {
                Triple(goalX, goalY, goalZ)
            }
        }
        val stepX = goalX - fromX
        val stepY = goalY - fromY
        val stepZ = goalZ - fromZ
        val length = sqrt(stepX * stepX + stepY * stepY + stepZ * stepZ)
        if (length == 0f) return Triple(fromX, fromY, fromZ)
        val samples = (length / 0.1f).toInt().coerceAtLeast(1)
        var lastX = fromX
        var lastY = fromY
        var lastZ = fromZ
        for (i in 1..samples) {
            val t = i.toFloat() / samples
            val x = fromX + stepX * t
            val y = fromY + stepY * t
            val z = fromZ + stepZ * t
            if (blocked(x, y, z)) return Triple(lastX, lastY, lastZ)
            lastX = x
            lastY = y
            lastZ = z
        }
        return Triple(goalX, goalY, goalZ)
    }
}
