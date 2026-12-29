package game.shared

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

/** Server-side city pose validation. Coordinates and distance budgets match the legacy protocol. */
object CityMovement {
    const val LIMIT = 3200f
    private const val RADIUS = .3f

    fun grounded(x: Float, y: Float, z: Float, tolerance: Float = .02f): Boolean =
        abs(y - CityTerrain.walkingHeight(x,z)) <= tolerance

    fun resolvePose(
        fromX: Float, fromY: Float, fromZ: Float,
        toX: Float, toY: Float, toZ: Float,
        elapsedSeconds: Float, budget: WorldCollision.PoseBudget? = null,
        maxHorizontalSpeed: Float = WorldCollision.MAX_HORIZONTAL_SPEED,
    ): Triple<Float, Float, Float> {
        if (!toX.isFinite() || !toY.isFinite() || !toZ.isFinite())
            return Triple(fromX,fromY,fromZ)
        val elapsed = elapsedSeconds.coerceIn(0f,WorldCollision.POSE_BUDGET_SECONDS)
        val dx = toX.coerceIn(-LIMIT,LIMIT)-fromX
        val dz = toZ.coerceIn(-LIMIT,LIMIT)-fromZ
        val dy = toY.coerceIn(-LIMIT,LIMIT)-fromY
        val horizontal = hypot(dx,dz)
        val maxHorizontal = maxHorizontalSpeed*elapsed + (budget?.horizontal ?: 0f)
        val maxVertical = WorldCollision.MAX_VERTICAL_SPEED*elapsed + (budget?.vertical ?: 0f)
        var scale = 1f
        if (horizontal > maxHorizontal && horizontal > 0f) scale = minOf(scale,maxHorizontal/horizontal)
        if (abs(dy) > maxVertical) scale = minOf(scale,maxVertical/abs(dy))
        val length = maxOf(horizontal*scale,abs(dy)*scale)
        val steps = ceil(length/.1f).toInt().coerceAtLeast(1)
        var x = fromX
        var y = fromY
        var z = fromZ
        for (i in 1..steps) {
            val t = scale*i/steps
            val nx = fromX+dx*t
            val nz = fromZ+dz*t
            val ny = maxOf(fromY+dy*t,CityTerrain.walkingHeight(nx,nz))
            if (!CityBuildings.canStand(nx,nz,RADIUS)) break
            x = nx
            y = ny
            z = nz
        }
        budget?.update(maxHorizontal-hypot(x-fromX,z-fromZ),maxVertical-abs(y-fromY))
        return Triple(x,y,z)
    }
}
