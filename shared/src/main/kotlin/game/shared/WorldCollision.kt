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
    const val WALK_SPEED = 2.25f
    const val SPRINT_MULTIPLIER = 2.4f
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
    const val MAP_LIMIT = Terrain.EXTENT - 2f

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
        val radius = Terrain.EXTENT / 4
        for (i in -radius until radius) for (j in -radius until radius) {
            val x = i * 4 + 0.8f + random.nextFloat() * 2.4f
            val z = j * 4 + 0.8f + random.nextFloat() * 2.4f
            val y = Terrain.walkingHeight(x, z)
            if (x*x + z*z < 81f || abs(x) < 2.7f || abs(z) < 2f || y < -0.05f ||
                (x in -6f..0f && z in -19f..-6f) ||
                abs(x - z) < 1.3f || CreepCamp.radius(x,z) < 6f ||
                (abs(x)<19f && z in 21f..53f) || Terrain.roadDistance(x,z)<1.9f ||
                Stable.insideYard(x, z, margin = 2.5f) ||
                random.nextFloat() < 0.32f) continue
            val height = 3.2f + random.nextFloat() * 2.5f
            add(Solid("Дерево", x, y - 0.35f, z, 0.38f, height, 0.38f))
        }
    }
    val tents = listOf(-2f, 2f).map { offset ->
        Solid("Палатка", CreepCamp.X - 2.9f, 0f, CreepCamp.Z + offset, 2.4f, 1.9f, 2.4f)
    }
    enum class Building(val title: String, val x: Float) {
        SHOP("Лавка",-9f), LAB("Лаборатория",9f);

        fun inside(px: Float,z: Float) = abs(px-x)<3.84f && z>40.16f && z<47.84f

        fun walls() = buildList {
            add(Solid(title,x,0f,48f,8.3f,4.5f,0.32f))
            for (side in listOf(-1f,1f)) {
                add(Solid(title,x+side*4f,0f,44f,0.32f,4.5f,8f))
                add(Solid(title,x+side*2.65f,0f,40f,2.7f,4.5f,0.32f))
            }
            add(Solid(title,x,3.4f,40f,2.6f,1.1f,0.32f))
            add(Solid(title,x,4.5f,44f,8.5f,0.3f,8.5f))
        }
    }
    val buildingWalls = Building.entries.flatMap { it.walls() }
    val town = buildList {
        for (side in listOf(-1f,1f)) for (row in listOf(24f,30f)) {
            add(Solid("Дом",side*7f,0f,row,4.5f,if (row==30f) 5.4f else 3.8f,4f))
            add(Solid("Мастерская",side*15f,0f,row,4f,3.2f,4.4f))
        }
        add(Solid("Церковь",0f,0f,51f,7f,6f,4f))
    }
    val homes = town.filter { it.z == 30f && it.width == 4.5f }.associateWith { house ->
        val x = house.x
        buildList {
            add(house.copy(z=28.1f, depth=0.2f))
            for (side in listOf(-1f,1f)) {
                add(house.copy(x=x+side*2.15f, width=0.2f))
                add(house.copy(x=x+side*1.5f, z=31.9f, width=1.5f, depth=0.2f))
            }
            add(house.copy(y=2.4f, height=house.height-2.4f))
        }
    }
    val church = town.single { it.name == "Церковь" }
    val chapelWalls = buildList {
        add(church.copy(z=52.9f,depth=0.2f))
        for (side in listOf(-1f,1f)) {
            add(church.copy(x=side*3.4f,width=0.2f))
            add(church.copy(x=side*2.25f,z=49.1f,width=2.5f,depth=0.2f))
        }
        add(church.copy(y=2.6f,height=3.4f))
    }
    val chapelFixtures = buildList {
        for (side in listOf(-1f,1f)) for (row in listOf(50f,51.3f))
            add(Solid("Скамья",side*2.15f,0f,row,1.55f,0.87f,0.46f))
        add(Solid("Алтарь",0f,0f,52.57f,2.2f,1f,0.42f))
        add(Solid("Отец Матвей",0f,0f,52f,0.46f,1.65f,0.4f))
    }
    val townSolids = town.flatMap {
        if (it == church) chapelWalls + chapelFixtures else homes[it] ?: listOf(it)
    }
    val stable = Stable.obstacles.map {
        Solid(it.name, it.x, it.y, it.z, it.width, it.height, it.depth)
    }
    val obstacles = CUBES + MERCHANT + CHEST + trees + tents + buildingWalls + townSolids + stable

    private const val CELL_SIZE = 4f

    private fun cell(position: Float) = kotlin.math.floor(position / CELL_SIZE).toInt()

    // Pad cells for body and camera queries at cell boundaries.
    private val obstaclesByCell = buildMap<Pair<Int, Int>, MutableList<Solid>> {
        for (solid in obstacles) {
            for (x in cell(solid.minX - 0.5f)..cell(solid.maxX + 0.5f)) {
                for (z in cell(solid.minZ - 0.5f)..cell(solid.maxZ + 0.5f)) {
                    getOrPut(x to z) { mutableListOf() }.add(solid)
                }
            }
        }
    }

    fun nearbyObstacles(x: Float, z: Float): List<Solid> =
        obstaclesByCell[cell(x) to cell(z)].orEmpty()

    fun blocked(x: Float, y: Float, z: Float): Boolean {
        val minX = x - BODY_WIDTH / 2f
        val maxX = x + BODY_WIDTH / 2f
        val minY = y
        val maxY = y + BODY_HEIGHT
        val minZ = z - BODY_DEPTH / 2f
        val maxZ = z + BODY_DEPTH / 2f
        return nearbyObstacles(x,z).any { solid ->
            minX < solid.maxX && maxX > solid.minX &&
                minY < solid.maxY && maxY > solid.minY &&
                minZ < solid.maxZ && maxZ > solid.minZ
        }
    }

    /**
     * Стоит ли игрок ногой на поверхности: на земле или на крышке препятствия.
     * [tolerance] — допустимый зазор по высоте. Сервер не знает клиентского
     * флага onGround, поэтому проверяет опору по своему последнему положению.
     */
    fun grounded(x: Float, y: Float, z: Float, tolerance: Float = 0.02f): Boolean {
        if (y <= Terrain.walkingHeight(x.coerceIn(-MAP_LIMIT, MAP_LIMIT), z.coerceIn(-MAP_LIMIT, MAP_LIMIT)) + tolerance) return true
        val minX = x - BODY_WIDTH / 2f
        val maxX = x + BODY_WIDTH / 2f
        val minZ = z - BODY_DEPTH / 2f
        val maxZ = z + BODY_DEPTH / 2f
        return nearbyObstacles(x, z).any { solid ->
            minX < solid.maxX && maxX > solid.minX &&
                minZ < solid.maxZ && maxZ > solid.minZ &&
                abs(y - solid.maxY) <= tolerance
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
        maxHorizontalSpeed: Float = MAX_HORIZONTAL_SPEED,
    ): Triple<Float, Float, Float> {
        val elapsed = elapsedSeconds.coerceIn(0f, POSE_BUDGET_SECONDS)
        val cappedX = toX.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val cappedY = toY.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val cappedZ = toZ.coerceIn(-MAP_LIMIT, MAP_LIMIT)
        val dx = cappedX - fromX
        val dy = cappedY - fromY
        val dz = cappedZ - fromZ
        val horizontal = sqrt(dx * dx + dz * dz)
        val maxHorizontal = maxHorizontalSpeed * elapsed + (budget?.horizontal ?: 0f)
        val maxVertical = MAX_VERTICAL_SPEED * elapsed + (budget?.vertical ?: 0f)
        var scale = 1f
        if (horizontal > maxHorizontal && horizontal > 0f) scale = minOf(scale, maxHorizontal / horizontal)
        if (abs(dy) > maxVertical) scale = minOf(scale, maxVertical / abs(dy))
        val goalX = fromX + dx * scale
        val goalY = maxOf(fromY + dy * scale, Terrain.walkingHeight(goalX, fromZ + dz * scale))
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
            val y = maxOf(fromY + stepY * t, Terrain.walkingHeight(x, z))
            if (blocked(x, y, z)) return Triple(lastX, lastY, lastZ)
            lastX = x
            lastY = y
            lastZ = z
        }
        return Triple(goalX, goalY, goalZ)
    }
}
