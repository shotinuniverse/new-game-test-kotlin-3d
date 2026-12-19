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
    // Carry only unused distance across packets, never a fresh allowance per request.
    class PoseBudget {
        var horizontal = POSE_SLACK
            private set
        var vertical = POSE_SLACK
            private set

        internal fun update(remainingHorizontal: Float, remainingVertical: Float) {
            horizontal = remainingHorizontal.coerceIn(0f, POSE_SLACK)
            vertical = remainingVertical.coerceIn(0f, POSE_SLACK)
        }
    }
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
    // One jittered candidate per grove cell, identical on the client and server.
    val trees = buildList {
        val random = kotlin.random.Random(17431)
        for (i in -8..7) for (j in -8..7) {
            val x = i * 4 + 0.8f + random.nextFloat() * 2.4f
            val z = j * 4 + 0.8f + random.nextFloat() * 2.4f
            val y = Terrain.height(x, z)
            if (x*x + z*z < 81f || abs(x) < 2.7f || abs(z) < 2f || y < -0.05f ||
                abs(x - z) < 1.3f || CreepCamp.radius(x,z) < 6f ||
                random.nextFloat() < 0.32f) continue
            val height = 3.2f + random.nextFloat() * 2.5f
            add(Solid("Дерево", x, y - 0.35f, z, 0.38f, height, 0.38f))
        }
    }
    val tents = listOf(-2f, 2f).map { offset ->
        Solid("Палатка", CreepCamp.X + 2.9f, 0f, CreepCamp.Z + offset, 2.4f, 1.9f, 2.4f)
    }
    val laboratoryWalls = listOf(
        Solid("Стена лаборатории",14.5f,-0.8f,11.5f,5.8f,3.5f,0.24f),
        Solid("Стена лаборатории",11.6f,-0.8f,8.5f,0.24f,3.5f,6f),
        Solid("Стена лаборатории",17.4f,-0.8f,8.5f,0.24f,3.5f,6f),
    )
    val obstacles = CUBES + MERCHANT + CHEST + trees + tents + laboratoryWalls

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
        budget: PoseBudget? = null,
    ): Triple<Float, Float, Float> {
        val elapsed = elapsedSeconds.coerceIn(0f, POSE_BUDGET_SECONDS)
        val cappedX = toX.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val cappedY = toY.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val cappedZ = toZ.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val dx = cappedX - fromX
        val dy = cappedY - fromY
        val dz = cappedZ - fromZ
        val horizontal = sqrt(dx * dx + dz * dz)
        val maxHorizontal = MAX_HORIZONTAL_SPEED * elapsed + (budget?.horizontal ?: 0f)
        val maxVertical = MAX_VERTICAL_SPEED * elapsed + (budget?.vertical ?: 0f)
        var scale = 1f
        if (horizontal > maxHorizontal && horizontal > 0f) scale = minOf(scale, maxHorizontal / horizontal)
        if (abs(dy) > maxVertical) scale = minOf(scale, maxVertical / abs(dy))
        val goalX = fromX + dx * scale
        val goalY = maxOf(fromY + dy * scale, Terrain.height(goalX, fromZ + dz * scale))
        val goalZ = fromZ + dz * scale
        val result = sweep(fromX, fromY, fromZ, goalX, goalY, goalZ)
        budget?.update(
            maxHorizontal - kotlin.math.hypot(result.first - fromX, result.third - fromZ),
            maxVertical - abs(result.second - fromY),
        )
        return result
    }

    private fun sweep(
        fromX: Float, fromY: Float, fromZ: Float,
        goalX: Float, goalY: Float, goalZ: Float,
    ): Triple<Float, Float, Float> {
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
        val samples = kotlin.math.ceil(length / 0.1f).toInt().coerceAtLeast(1)
        var lastX = fromX
        var lastY = fromY
        var lastZ = fromZ
        for (i in 1..samples) {
            val t = i.toFloat() / samples
            val x = fromX + stepX * t
            val z = fromZ + stepZ * t
            val y = maxOf(fromY + stepY * t, Terrain.height(x, z))
            if (blocked(x, y, z)) return Triple(lastX, lastY, lastZ)
            lastX = x
            lastY = y
            lastZ = z
        }
        return Triple(goalX, goalY, goalZ)
    }
}
