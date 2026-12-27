package game.shared

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** A world-owned simulation, updated once per tick regardless of observers. */
class AnimalSystem(private val random: Random = Random.Default) {
    private val navigation = CreepNavigation(TownWalkArea::contains)
    private var x = 0f
    private var z = 35f
    private var yaw = 0f
    private var targetX = x
    private var targetZ = z
    private var speed = 1f
    private var state = AnimalState.WALK
    private var sittingRemaining = 0f
    private var stuckSeconds = 0f
    private var needsTarget = true

    fun update(dt: Float) {
        if (dt <= 0f) return
        if (state == AnimalState.SIT) {
            sittingRemaining -= dt
            if (sittingRemaining > 0f) return
            state = AnimalState.WALK
            needsTarget = true
        }
        if (needsTarget && !chooseTarget()) return
        val (nextX, nextZ) = navigation.step(x, z, targetX, targetZ, speed * dt)
        val moved = hypot(nextX - x, nextZ - z)
        if (moved > 0.0001f) {
            yaw = atan2(nextX - x, nextZ - z)
            x = nextX; z = nextZ
            stuckSeconds = 0f
        } else {
            stuckSeconds += dt
        }
        if (hypot(targetX - x, targetZ - z) < 0.15f) {
            needsTarget = true
            navigation.reset()
            if (random.nextFloat() < 0.35f) {
                state = AnimalState.SIT
                sittingRemaining = 5f + random.nextFloat() * 25f
            }
        } else if (stuckSeconds >= 2f) {
            needsTarget = true
            stuckSeconds = 0f
            navigation.reset()
        }
    }

    private fun chooseTarget(): Boolean {
        repeat(30) {
            val angle = random.nextFloat() * (2f * PI.toFloat())
            val distance = 3f + random.nextFloat() * 12f
            val tx = x + sin(angle) * distance
            val tz = z + cos(angle) * distance
            if (TownWalkArea.contains(tx, tz) && !WorldCollision.blocked(tx, Terrain.walkingHeight(tx, tz), tz)) {
                targetX = tx; targetZ = tz
                speed = 0.7f + random.nextFloat() * 0.6f
                needsTarget = false
                return true
            }
        }
        return false
    }

    fun snapshots() = listOf(EntitySnapshot(
        id = 2300L, x = x, y = Terrain.walkingHeight(x, z), z = z, yaw = yaw,
        type = WorldRules.CAT_TYPE, hp = 1, maxHp = 1, weapon = Weapon.HOLSTERED,
        // Signal the rise while the paws are still planted, before navigation resumes.
        animalState = if (state == AnimalState.SIT && sittingRemaining <= CAT_STAND_SECONDS)
            AnimalState.WALK else state,
    ))
}
