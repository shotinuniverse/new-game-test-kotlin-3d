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
     * и которая не оказывается внутри препятствия.
     *
     * Прямой отрезок упирается в стену, если клиент обошёл её или спрыгнул с платформы:
     * тогда шаг идёт по осям (сначала горизонталь, потом высота, и наоборот) или
     * чуть в сторону. Берётся вариант ближе к запросу. Сквозь стену по-прежнему нельзя.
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
        val maxHorizontal = MAX_HORIZONTAL_SPEED * elapsed + POSE_SLACK
        val maxVertical = MAX_VERTICAL_SPEED * elapsed + POSE_SLACK
        if (blocked(fromX, fromY, fromZ)) {
            val escape = limitStep(fromX, fromY, fromZ, cappedX, cappedY, cappedZ, maxHorizontal, maxVertical)
            return if (blocked(escape.first, escape.second, escape.third)) {
                Triple(fromX, fromY, fromZ)
            } else {
                escape
            }
        }
        val direct = limitAndFollow(fromX, fromY, fromZ, cappedX, cappedY, cappedZ, maxHorizontal, maxVertical)
        val alongGround = horizontalThenVertical(
            fromX, fromY, fromZ, cappedX, cappedY, cappedZ, maxHorizontal, maxVertical,
        )
        val climb = verticalThenHorizontal(
            fromX, fromY, fromZ, cappedX, cappedY, cappedZ, maxHorizontal, maxVertical,
        )
        var best = closer(direct, alongGround, cappedX, cappedY, cappedZ)
        best = closer(best, climb, cappedX, cappedY, cappedZ)
        for (side in lateralSteps(fromX, fromY, fromZ, cappedX, cappedZ, maxHorizontal)) {
            best = closer(best, side, cappedX, cappedY, cappedZ)
        }
        return best
    }

    /** Горизонталь в пределах бюджета, затем высота. Так сходят с платформы, не падая в её объём. */
    private fun horizontalThenVertical(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
        maxHorizontal: Float,
        maxVertical: Float,
    ): Triple<Float, Float, Float> {
        val flat = limitAndFollow(fromX, fromY, fromZ, toX, fromY, toZ, maxHorizontal, maxVertical)
        return limitAndFollow(flat.first, flat.second, flat.third, flat.first, toY, flat.third, maxHorizontal, maxVertical)
    }

    /** Сначала высота, потом горизонталь — чтобы зайти на блок, а не упереться в его стенку. */
    private fun verticalThenHorizontal(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
        maxHorizontal: Float,
        maxVertical: Float,
    ): Triple<Float, Float, Float> {
        val risen = limitAndFollow(fromX, fromY, fromZ, fromX, toY, fromZ, maxHorizontal, maxVertical)
        return limitAndFollow(risen.first, risen.second, risen.third, toX, risen.second, toZ, maxHorizontal, maxVertical)
    }

    /** Короткий шаг перпендикулярно цели: обход, когда и прямая, и оси смотрят в стену. */
    private fun lateralSteps(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toZ: Float,
        maxHorizontal: Float,
    ): List<Triple<Float, Float, Float>> {
        val dx = toX - fromX
        val dz = toZ - fromZ
        val len = sqrt(dx * dx + dz * dz)
        if (len < 0.001f || maxHorizontal <= 0f) return emptyList()
        val side = minOf(maxHorizontal, 1.5f)
        val px = dz / len * side
        val pz = -dx / len * side
        return listOf(
            follow(fromX, fromY, fromZ, (fromX + px).coerceIn(-MAP_LIMIT, MAP_LIMIT), fromY, (fromZ + pz).coerceIn(-MAP_LIMIT, MAP_LIMIT)),
            follow(fromX, fromY, fromZ, (fromX - px).coerceIn(-MAP_LIMIT, MAP_LIMIT), fromY, (fromZ - pz).coerceIn(-MAP_LIMIT, MAP_LIMIT)),
        )
    }

    private fun closer(
        current: Triple<Float, Float, Float>,
        candidate: Triple<Float, Float, Float>,
        toX: Float,
        toY: Float,
        toZ: Float,
    ): Triple<Float, Float, Float> {
        fun gap(point: Triple<Float, Float, Float>): Float {
            val dx = point.first - toX
            val dy = point.second - toY
            val dz = point.third - toZ
            return dx * dx + dy * dy + dz * dz
        }
        return if (gap(candidate) + 0.0001f < gap(current)) candidate else current
    }

    private fun limitAndFollow(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
        maxHorizontal: Float,
        maxVertical: Float,
    ): Triple<Float, Float, Float> {
        val goal = limitStep(fromX, fromY, fromZ, toX, toY, toZ, maxHorizontal, maxVertical)
        return follow(fromX, fromY, fromZ, goal.first, goal.second, goal.third)
    }

    private fun limitStep(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
        maxHorizontal: Float,
        maxVertical: Float,
    ): Triple<Float, Float, Float> {
        val dx = toX - fromX
        val dy = toY - fromY
        val dz = toZ - fromZ
        val horizontal = sqrt(dx * dx + dz * dz)
        var scale = 1f
        if (horizontal > maxHorizontal && horizontal > 0f) scale = minOf(scale, maxHorizontal / horizontal)
        if (abs(dy) > maxVertical) scale = minOf(scale, maxVertical / abs(dy))
        return Triple(fromX + dx * scale, fromY + dy * scale, fromZ + dz * scale)
    }

    /** Последняя свободная точка отрезка. Если путь чист — сам конец. */
    private fun follow(
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
    ): Triple<Float, Float, Float> {
        val stepX = toX - fromX
        val stepY = toY - fromY
        val stepZ = toZ - fromZ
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
        return Triple(toX, toY, toZ)
    }
}
