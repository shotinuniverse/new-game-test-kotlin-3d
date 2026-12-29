package game.shared

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class Weapon { SWORD, PISTOL, HOLSTERED }

data class ShotPoint(val x: Float, val y: Float, val z: Float) {
    fun distanceSquared(other: ShotPoint) = WorldRules.distanceSquared(x - other.x, y - other.y, z - other.z)
}

data class ShotTarget(val id: Long, val feet: ShotPoint, val radius: Float, val height: Float) {
    fun contains(point: ShotPoint): Boolean {
        val dx = point.x - feet.x
        val dz = point.z - feet.z
        return point.y in feet.y..feet.y + height && dx * dx + dz * dz <= radius * radius
    }
}

data class ProjectileView(val previous: ShotPoint, val point: ShotPoint)

object Flintlock {
    const val DRAW_SECONDS = 0.48f
    const val MAX_PITCH = 1.5f
    const val MUZZLE_HEIGHT = 1.13f
    const val AMMO_PRICE = 5
    const val MAX_SECONDS = 0.57f
    const val BANDIT_TYPE = "bandit"
    const val MAX_CONDITION = 100

    /**
     * Осечка — свойство одного заряда: он тратится, пули и выстрела нет.
     * Навык снижает шанс с 10% до 1%, износ (#32) добавляет до 6%,
     * а сырость/дождь — 15%. Пока системы обслуживания и погоды нет,
     * сервер передаёт чистый сухой пистолет: condition = 100, wet = false.
     */
    const val BASE_MISFIRE_CHANCE = 0.10f
    const val MASTERED_MISFIRE_REDUCTION = 0.09f
    const val WORN_MISFIRE_BONUS = 0.06f
    const val WET_MISFIRE_BONUS = 0.15f
    const val MAX_MISFIRE_CHANCE = 0.35f

    fun bladeClear(attacker: ShotPoint, target: ShotPoint, cityWorld: Boolean = false) =
        clearLine(muzzle(attacker), target.copy(y = target.y + 1.05f), cityWorld)

    // Тело не должно перекрывать ствол ближайшего дерева, иначе разбойник застревает в коллизии.
    val bandit = CreepCamp.Spawn(1005L, -23f, -5.8f)
    const val BANDIT_HP = 90
    const val BANDIT_RANGE = 9f
    private const val SPEED = 28f
    private const val DROP = 11f
    private const val STEP = 1f / 360f

    fun spread(dexterity: Int, skill: Int): Float = (0.158f - (dexterity - 1) * 0.003f - skill * 0.00052f)
    fun reloadSeconds(skill: Int): Float = 3.6f - 0.013f * skill
    fun damage(elapsed: Float, fromBandit: Boolean): Int =
        ((if (fromBandit) 21 else 46) * (1f - 0.48f * elapsed / MAX_SECONDS)).toInt()

    fun misfireChance(skill: Int, condition: Int = MAX_CONDITION, wet: Boolean = false): Float {
        val trained = skill.coerceIn(0, 100) / 100f
        val wear = (MAX_CONDITION - condition.coerceIn(0, MAX_CONDITION)) / MAX_CONDITION.toFloat()
        return (BASE_MISFIRE_CHANCE - MASTERED_MISFIRE_REDUCTION * trained +
            WORN_MISFIRE_BONUS * wear + if (wet) WET_MISFIRE_BONUS else 0f)
            .coerceIn(0f, MAX_MISFIRE_CHANCE)
    }

    /** [roll] — равномерное случайное число из [0, 1); решение всегда принимает сервер. */
    fun misfires(
        skill: Int,
        roll: Float,
        condition: Int = MAX_CONDITION,
        wet: Boolean = false,
    ): Boolean = roll < misfireChance(skill, condition, wet)

    fun muzzle(feet: ShotPoint) = feet.copy(y = feet.y + MUZZLE_HEIGHT)

    private fun solid(p: ShotPoint, cityWorld: Boolean): Boolean =
        if (cityWorld) p.y < CityTerrain.height(p.x,p.z) || CityBuildings.blocked(p.x,p.z,0f,p.y)
        else p.y < Terrain.height(p.x, p.z) || WorldCollision.nearbyObstacles(p.x, p.z).any {
            p.x >= it.minX && p.x <= it.maxX && p.y >= it.minY && p.y <= it.maxY && p.z >= it.minZ && p.z <= it.maxZ
        }

    fun clearLine(from: ShotPoint, to: ShotPoint, cityWorld: Boolean = false): Boolean {
        val steps = kotlin.math.ceil(sqrt(from.distanceSquared(to)) / 0.08f).toInt().coerceAtLeast(1)
        return (1..steps).none { index ->
            val t = index.toFloat() / steps
            solid(ShotPoint(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t, from.z + (to.z - from.z) * t),cityWorld)
        }
    }

    fun pitch(from: ShotPoint, to: ShotPoint) =
        atan2(to.y - from.y, hypot(to.x - from.x, to.z - from.z)).coerceIn(-MAX_PITCH, MAX_PITCH)

    fun fire(origin: ShotPoint, yaw: Float, pitch: Float, spread: Float, random: Random = Random.Default, cityWorld: Boolean = false): Projectile {
        val angle = random.nextFloat() * (2f * kotlin.math.PI.toFloat())
        val radius = sqrt(random.nextFloat()) * spread
        val directionYaw = yaw + cos(angle) * radius
        val directionPitch = (pitch + sin(angle) * radius).coerceIn(-MAX_PITCH, MAX_PITCH)
        val horizontal = cos(directionPitch) * SPEED
        return Projectile(origin, ShotPoint(sin(directionYaw) * horizontal, sin(directionPitch) * SPEED,
            -cos(directionYaw) * horizontal), cityWorld)
    }

    data class Impact(val point: ShotPoint, val elapsed: Float, val targetId: Long?)

    class Projectile internal constructor(private val origin: ShotPoint, private val velocity: ShotPoint, private val cityWorld: Boolean = false) {
        private var elapsed = 0f
        private var available = 0f
        private var point = origin
        var finished = false
            private set

        fun advance(dt: Float, targets: List<ShotTarget>): Impact? {
            if (finished) return null
            available += dt.coerceAtLeast(0f)
            while (available >= STEP) {
                available -= STEP
                elapsed = minOf(elapsed + STEP, MAX_SECONDS)
                point = at(elapsed)
                val wall = solid(point,cityWorld)
                val target = if (wall) null else targets.firstOrNull { it.contains(point) }
                if (wall || target != null || elapsed == MAX_SECONDS) {
                    finished = true
                    return Impact(point, elapsed, target?.id)
                }
            }
            return null
        }

        fun view() = ProjectileView(at((elapsed - 0.026f).coerceAtLeast(0f)), point)

        private fun at(t: Float) = ShotPoint(origin.x + velocity.x * t,
            origin.y + velocity.y * t - 0.5f * DROP * t * t, origin.z + velocity.z * t)
    }
}

/** The bandit fires a loaded shot, reloads outside melee and switches to steel if rushed. */
class BanditArms {
    enum class Action { WAIT, APPROACH, SWING, FIRE }
    var weapon = Weapon.SWORD
        private set
    private var reloadLeft = 0f
    private var timer = 0f

    fun update(dt: Float, distance: Float, lineOfSight: Boolean): Action {
        timer = (timer - dt).coerceAtLeast(0f)
        val desired = if (distance > 2.1f && lineOfSight && distance <= Flintlock.BANDIT_RANGE) Weapon.PISTOL else Weapon.SWORD
        if (desired != weapon) {
            weapon = desired
            timer = Flintlock.DRAW_SECONDS
        }
        if (weapon == Weapon.SWORD) {
            if (distance > CombatRules.BANDIT_REACH || !lineOfSight) return Action.APPROACH
            if (timer > 0f) return Action.WAIT
            timer = 0.92f
            return Action.SWING
        }
        reloadLeft = (reloadLeft - dt).coerceAtLeast(0f)
        if (timer > 0f || reloadLeft > 0f) return Action.WAIT
        reloadLeft = 3.4f
        return Action.FIRE
    }
}
