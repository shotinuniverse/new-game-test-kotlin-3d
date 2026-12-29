package game.shared

import kotlin.math.cos
import kotlin.math.PI

object WorldTime {
    // Temporary daytime mode for exploring the city. Set to false to restore the cycle.
    const val FORCE_DAY = true
    const val DAY_MILLIS = 24L * 60 * 1000
    fun displayMillis(millis: Long): Long = if (FORCE_DAY)
        millis - Math.floorMod(millis,DAY_MILLIS) + DAY_MILLIS/2 else millis
    fun hour(millis: Long): Double = Math.floorMod(millis, DAY_MILLIS).toDouble() / DAY_MILLIS * 24
    fun daylight(millis: Long): Float {
        val sun = -cos(hour(millis) / 24 * PI * 2)
        val t = ((sun + 0.22) / 0.65).coerceIn(0.0, 1.0)
        return (t * t * (3 - 2 * t)).toFloat()
    }
}
