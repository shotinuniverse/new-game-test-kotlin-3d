package game.shared

import kotlin.math.*

data class CityPoint(val x: Float, val z: Float)
data class CityRiver(val width: Float, val points: List<CityPoint>)
data class CityBridge(val x: Float, val z: Float, val width: Float, val depth: Float) {
    fun edgeDistance(px: Float, pz: Float): Float =
        max(abs(px-x)-width/2f, abs(pz-z)-depth/2f)
}

/** World coordinates in metres. No world-sized arrays are allocated. */
object CityTerrain {
    const val CHUNK_SIZE = 64
    const val WATER_LEVEL = -0.26f
    const val DECK_HEIGHT = 0.22f
    val rivers: List<CityRiver> get() = CityWaterData.rivers
    // The surveyed rectangles occasionally end in the channel. Extend only the
    // longitudinal ends to the bank so the rendered deck connects to land.
    val bridges: List<CityBridge> by lazy {
        CityWaterData.bridges.map { bridge ->
            val alongX = bridge.width > bridge.depth
            val half = (if (alongX) bridge.width else bridge.depth) / 2f
            fun extension(sign: Float): Float {
                var extra = 0f
                while (extra < 64f) {
                    val d = sign * (half + extra)
                    val x = bridge.x + if (alongX) d else 0f
                    val z = bridge.z + if (alongX) 0f else d
                    if (bankDistance(x,z) >= 2f) break
                    extra += .5f
                }
                return extra
            }
            val before = extension(-1f)
            val after = extension(1f)
            val shift = (after-before)/2f
            if (alongX) bridge.copy(x=bridge.x+shift,width=bridge.width+before+after)
            else bridge.copy(z=bridge.z+shift,depth=bridge.depth+before+after)
        }
    }

    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t*t*(3f-2f*t)
    }

    /** Signed distance to the nearest bank, negative inside the channel. */
    fun bankDistance(x: Float, z: Float): Float {
        var nearest = Float.MAX_VALUE
        for (river in rivers) for (i in 1 until river.points.size) {
            val a = river.points[i-1]
            val b = river.points[i]
            val dx = b.x-a.x
            val dz = b.z-a.z
            val t = (((x-a.x)*dx+(z-a.z)*dz)/(dx*dx+dz*dz)).coerceIn(0f,1f)
            val distance = hypot(x-a.x-t*dx, z-a.z-t*dz)-river.width/2f
            nearest = min(nearest, distance)
        }
        return nearest
    }

    /** Continuous field sampled identically on either side of a chunk boundary. */
    fun height(x: Float, z: Float): Float {
        val bank = bankDistance(x,z)
        val outside = smooth((hypot(x,z)-650f)/500f)
        val hills = outside * (1.1f + .7f*sin(x*.009f)*cos(z*.011f) +
            .35f*sin(x*.021f+z*.017f))
        if (bank < 0f) return WATER_LEVEL - .9f*smooth(-bank/3f)
        return WATER_LEVEL + (hills-WATER_LEVEL)*smooth(bank/4f)
    }

    /** Deck and approach heights for both rendering and future movement checks. */
    fun walkingHeight(x: Float, z: Float): Float {
        val ground = height(x,z)
        var result = ground
        for (bridge in bridges) {
            val edge = bridge.edgeDistance(x,z)
            if (edge <= 3f) {
                val blend = 1f-smooth(edge/3f)
                result = max(result, ground + (DECK_HEIGHT-ground)*blend)
            }
        }
        return result
    }

    fun isWater(x: Float, z: Float): Boolean =
        height(x,z) < WATER_LEVEL && bridges.none { it.edgeDistance(x,z) <= 0f }
}
