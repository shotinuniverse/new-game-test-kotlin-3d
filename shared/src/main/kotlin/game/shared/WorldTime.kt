package game.shared

import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin

object WorldTime {
    const val DAY_MILLIS = 24L * 60 * 1000
    fun hour(millis: Long): Double = Math.floorMod(millis, DAY_MILLIS).toDouble() / DAY_MILLIS * 24
    fun daylight(millis: Long): Float {
        val sun = -cos(hour(millis) / 24 * PI * 2)
        val t = ((sun + 0.22) / 0.65).coerceIn(0.0, 1.0)
        return (t * t * (3 - 2 * t)).toFloat()
    }

    /** Visible lunar month is compressed to 8 in-game days so all phases can be seen in a session. */
    const val LUNAR_CYCLE_DAYS = 8.0
    private const val LUNAR_EPOCH_SHIFT = 0.36

    data class Direction(val x: Float, val y: Float, val z: Float)

    private fun orbit(angle: Double): Direction {
        val c = cos(angle)
        val s = sin(angle)
        var x = c * 0.86
        var y = s * 0.78
        var z = -0.45 - 0.20 * s
        val len = kotlin.math.sqrt(x * x + y * y + z * z)
        return Direction((x / len).toFloat(), (y / len).toFloat(), (z / len).toFloat())
    }

    /** Solar hour angle: 6:00 sunrise due east, noon highest, 18:00 sunset west. */
    private fun sunAngle(millis: Long): Double = (hour(millis) - 6.0) / 24.0 * 2.0 * PI

    fun sunDirection(millis: Long): Direction = orbit(sunAngle(millis))

    /** 0 = new moon, 0.25 = waxing half, 0.5 = full, 0.75 = waning half, approaching 1 = new again. */
    fun moonPhase(millis: Long): Float {
        val days = millis.toDouble() / DAY_MILLIS.toDouble()
        val p = days / LUNAR_CYCLE_DAYS + LUNAR_EPOCH_SHIFT
        return (((p % 1.0) + 1.0) % 1.0).toFloat()
    }

    /** Moon advances through the same ecliptic as the sun; full moon is opposite the sun. */
    fun moonDirection(millis: Long): Direction = orbit(sunAngle(millis) + moonPhase(millis) * 2.0 * PI)
}
