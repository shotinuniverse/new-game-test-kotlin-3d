package game.shared

/**
 * Постоялый двор у северного выезда из города. Конюшня развёрнута воротами
 * прямо на запад, к главной дороге: от тракта идёт прямая земляная площадка
 * между двумя загонами, упирающаяся в открытые ворота сарая.
 */
object Stable {
    const val NAME = "Северная конюшня"
    const val CENTER_X = 12.5f
    const val CENTER_Z = 15.5f
    const val PAD_HALF_WIDTH = 7f
    const val PAD_HALF_DEPTH = 8.5f

    // Мировые габариты сарая после поворота: фасад со входом смотрит на запад.
    const val BARN_X = 16f
    const val BARN_Z = 15.6f
    const val BARN_WIDTH = 4.6f
    const val BARN_DEPTH = 8.2f
    const val EAVES_HEIGHT = 3.35f
    const val RIDGE_HEIGHT = 5.35f
    const val DOOR_X = 13.7f

    const val SIGN_X = 3.1f
    const val SIGN_Z = 12.9f
    private const val DRIVE_MIN_X = 0.6f
    private const val DRIVE_MAX_X = 13.7f
    private const val DRIVE_MIN_Z = 13.1f
    private const val DRIVE_MAX_Z = 16.1f

    data class Obstacle(
        val name: String,
        val x: Float,
        val z: Float,
        val width: Float,
        val depth: Float,
        val height: Float,
        val y: Float = 0f,
    )

    data class Fence(val x1: Float, val z1: Float, val x2: Float, val z2: Float)

    private val layoutWalls = listOf(
        // Исходный чертёж: сарай на севере, вход с юга. Поворот на -90° ставит
        // ворота к дороге; все публичные препятствия ниже уже мировые.
        Obstacle("Стена конюшни", 12.6f, 9.85f, 8.2f, 0.3f, 3.35f),
        Obstacle("Стена конюшни", 8.65f, 12f, 0.3f, 4.6f, 3.35f),
        Obstacle("Стена конюшни", 16.55f, 12f, 0.3f, 4.6f, 3.35f),
        Obstacle("Стена конюшни", 9.625f, 14.15f, 2.25f, 0.3f, 3.35f),
        Obstacle("Стена конюшни", 15.575f, 14.15f, 2.25f, 0.3f, 3.35f),
        Obstacle("Денник", 10.65f, 11.05f, 0.18f, 1.9f, 1.7f),
        Obstacle("Денник", 14.55f, 11.05f, 0.18f, 1.9f, 1.7f),
    )

    /**
     * Жерди загонов в исходном чертеже. После поворота северный загон остаётся
     * слева при движении от дороги, южный — справа; калитки смотрят на подъезд.
     */
    val planFences = listOf(
        // Загон Бурана (после поворота — северный, у дороги).
        Fence(5.6f, 15.6f, 10.6f, 15.6f),
        Fence(5.6f, 15.6f, 5.6f, 20.8f),
        Fence(10.6f, 15.6f, 10.6f, 20.8f),
        Fence(5.6f, 20.8f, 7.2f, 20.8f),
        Fence(9.4f, 20.8f, 10.6f, 20.8f),
        // Загон Вьюги (после поворота — южный, под сараем).
        Fence(12.4f, 15.6f, 14.4f, 15.6f),
        Fence(16.6f, 15.6f, 18.6f, 15.6f),
        Fence(12.4f, 15.6f, 12.4f, 20.8f),
        Fence(18.6f, 15.6f, 18.6f, 20.8f),
        Fence(12.4f, 20.8f, 18.6f, 20.8f),
    )

    private val layoutProps = listOf(
        Obstacle("Кормушка", 8.1f, 16.6f, 1.8f, 0.55f, 0.48f),
        Obstacle("Ясли", 16.8f, 19.95f, 1.7f, 0.55f, 0.85f),
        Obstacle("Поилка", 17.5f, 16.35f, 1.8f, 0.55f, 0.55f),
        Obstacle("Стог", 6.05f, 11.2f, 1.75f, 1.75f, 2.5f),
        Obstacle("Стог", 6.55f, 13.75f, 1.35f, 1.35f, 2.1f),
        Obstacle("Тюки сена", 17.9f, 13.05f, 1.45f, 0.8f, 1.15f),
        Obstacle("Телега", 18.35f, 11.55f, 3.1f, 1.35f, 1.7f),
        Obstacle("Коновязь", 19.45f, 16.8f, 0.18f, 2.6f, 1.12f),
        Obstacle("Колода для посадки", 12.9f, 21.8f, 1f, 0.6f, 0.42f),
        Obstacle("Бочка", 17.7f, 14.9f, 0.45f, 0.45f, 0.72f),
    )

    private fun rotate(o: Obstacle): Obstacle = o.copy(
        x = CENTER_X - (o.z - CENTER_Z),
        z = CENTER_Z + (o.x - CENTER_X),
        width = o.depth,
        depth = o.width,
    )

    private fun rotate(f: Fence): Fence = Fence(
        CENTER_X - (f.z1 - CENTER_Z), CENTER_Z + (f.x1 - CENTER_X),
        CENTER_X - (f.z2 - CENTER_Z), CENTER_Z + (f.x2 - CENTER_X),
    )

    val barnWalls: List<Obstacle> = layoutWalls.map(::rotate)
    val fences: List<Fence> = planFences.map(::rotate)
    val sign: Obstacle = Obstacle("Вывеска", SIGN_X, SIGN_Z, 0.22f, 0.22f, 2.25f)
    val props: List<Obstacle> = layoutProps.map(::rotate) + sign

    val obstacles: List<Obstacle> = barnWalls + fences.map { fence ->
        val horizontal = kotlin.math.abs(fence.x2 - fence.x1) >= kotlin.math.abs(fence.z2 - fence.z1)
        Obstacle(
            name = "Жерди загона",
            x = (fence.x1 + fence.x2) / 2f,
            z = (fence.z1 + fence.z2) / 2f,
            width = if (horizontal) kotlin.math.abs(fence.x2 - fence.x1) + 0.16f else 0.16f,
            depth = if (horizontal) 0.16f else kotlin.math.abs(fence.z2 - fence.z1) + 0.16f,
            height = 1.12f,
        )
    } + props

    // Два фонаря обрамляют прямой подъезд от главной дороги.
    val lampPosts = listOf(5.6f to 12.45f, 5.6f to 16.65f)

    private fun outside(x: Float, z: Float, minX: Float, maxX: Float, minZ: Float, maxZ: Float): Float =
        maxOf(minX - x, x - maxX, minZ - z, z - maxZ, 0f)

    private fun outsideYard(x: Float, z: Float): Float = minOf(
        outside(
            x, z,
            CENTER_X - PAD_HALF_WIDTH, CENTER_X + PAD_HALF_WIDTH,
            CENTER_Z - PAD_HALF_DEPTH, CENTER_Z + PAD_HALF_DEPTH,
        ),
        outside(x, z, DRIVE_MIN_X, DRIVE_MAX_X, DRIVE_MIN_Z, DRIVE_MAX_Z),
    )

    fun insideYard(x: Float, z: Float, margin: Float = 0f): Boolean = outsideYard(x, z) <= margin

    /** 0 на выровненном дворе и подъезде, 1 — за плавной каймой в четыре метра. */
    fun flatFactor(x: Float, z: Float): Float =
        smooth((outsideYard(x, z) / 4f).coerceIn(0f, 1f))

    /** Насколько точка попадает в утоптанную землю двора: 1 — земля, 0 — лужайка. */
    fun yardMix(x: Float, z: Float): Float =
        1f - smooth(((outsideYard(x, z) - 0.8f) / 2.2f).coerceIn(0f, 1f))

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)
}
