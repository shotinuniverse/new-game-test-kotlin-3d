package game.shared

import kotlin.math.max

/** Surface wetness and the fraction of the ground covered by reflecting puddles. */
data class WetnessState(val wetness: Float, val puddle: Float) {
    companion object {
        val NONE = WetnessState(0f, 0f)
    }
}

/**
 * Rain soaks the ground quickly; afterwards it dries noticeably slower. The result is a pure
 * function of world time and the deterministic weather history, so every client sees the same
 * wet paving and puddles without extra network state.
 */
object WetnessCycle {
    const val SAMPLE_MILLIS = 5_000L
    const val LOOKBACK_SAMPLES = 120
    const val SOAK_SECONDS = 13f
    const val DRY_SECONDS = 55f

    fun state(millis: Long): WetnessState {
        var wet = 0f
        val dt = SAMPLE_MILLIS / 1000f
        for (i in LOOKBACK_SAMPLES downTo 0) {
            val rain = WeatherCycle.state(millis - i * SAMPLE_MILLIS).rainAmount
            wet = if (rain > 0.02f) {
                wet + (rain - wet) * (dt / SOAK_SECONDS)
            } else {
                max(0f, wet - wet * (dt / DRY_SECONDS))
            }.coerceIn(0f, 1f)
        }
        return WetnessState(wet, puddle(wet))
    }

    fun puddle(wetness: Float): Float {
        val t = ((wetness - 0.55f) / 0.35f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
