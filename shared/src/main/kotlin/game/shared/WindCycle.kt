package game.shared

import kotlin.math.cos
import kotlin.math.sin

/** Deterministic wind shared by grass/trees, clouds and rain. */
data class WindState(val directionX: Float, val directionZ: Float, val strength: Float) {
    val vectorX: Float get() = directionX * strength
    val vectorZ: Float get() = directionZ * strength
}

object WindCycle {
    /**
     * Smooth gusts modulate a unit direction. Overcast and rain carry stronger wind;
     * the result is deterministic for a given world time and weather state.
     */
    fun state(millis: Long, weather: WeatherState): WindState {
        val t = millis / 1000.0
        val angle = 0.62 + 0.38 * sin(t * 0.043) + 0.17 * sin(t * 0.017 + 1.3)
        val gust = 0.48 + 0.24 * sin(t * 0.31) + 0.16 * sin(t * 0.73 + 2.1) + 0.10 * sin(t * 1.37 + 0.4)
        val weatherBoost = 0.62 + 0.46 * weather.cloudCover + 0.55 * weather.rainAmount
        return WindState(cos(angle).toFloat(), sin(angle).toFloat(), (gust * weatherBoost).toFloat().coerceIn(0.04f, 1.15f))
    }

    fun state(directionX: Float, directionZ: Float, strength: Float): WindState =
        WindState(directionX, directionZ, strength)

    /**
     * Integrated cloud displacement for a GLFW-local time (seconds). Unlike multiplying
     * the current wind vector by elapsed time, this displacement is monotonic: both
     * components have a positive base speed larger than all oscillation terms, so gusts
     * and veering cannot drag the whole cloud field backwards.
     */
    fun cloudOffset(seconds: Float): FloatArray {
        val t = seconds.toDouble()
        val x = 0.28 * (0.55 * t + 1.8 * sin(t * 0.07) + 0.7 * sin(t * 0.021 + 1.1))
        val z = 0.28 * (0.24 * t + 1.2 * sin(t * 0.05 + 0.5) + 0.4 * sin(t * 0.013))
        return floatArrayOf(x.toFloat(), z.toFloat())
    }
}
