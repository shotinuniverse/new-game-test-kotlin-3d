package game.shared

/** Deterministic weather clock shared by clients through the world time snapshot. */
object WorldWeather {
    /** Each spell lasts 1.5 in-game hours = 90 real seconds at the default 24-minute day. */
    const val PERIOD_MILLIS = 90_000L
    const val CYCLE_MILLIS = PERIOD_MILLIS * 3

    enum class Kind { CLEAR, WIND, RAIN }

    /** Target weather for the current spell. The client lets the sky ease toward these values. */
    data class State(val kind: Kind, val rain: Float, val wind: Float, val cloud: Float)

    fun stateAt(worldMillis: Long): State =
        when (Math.floorMod(worldMillis / PERIOD_MILLIS, 3L).toInt()) {
            0 -> State(Kind.CLEAR, 0f, 0.12f, 0.12f)
            1 -> State(Kind.WIND, 0f, 1f, 0.55f)
            else -> State(Kind.RAIN, 1f, 0.55f, 1f)
        }
}
