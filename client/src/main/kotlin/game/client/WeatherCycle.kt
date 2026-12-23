package game.client

import game.shared.WorldWeather
import kotlin.math.exp
import kotlin.math.min

/**
 * Slowly evolving visual weather for the shaders and rain particles.
 *
 * [WorldWeather] only gives the target for the current spell. Clouds have to gather before
 * precipitation can start, so [cloud] rises over tens of seconds, [rain] waits for almost full
 * cloud cover and only then starts to build. When the target clears, rain stops first and the
 * cloud deck breaks up afterwards. Cloud advection is integrated from the current wind instead
 * of multiplying absolute scene time by wind speed: a gust then accelerates the clouds already
 * in the sky instead of teleporting to a different noise field.
 */
internal object WeatherCycle {
    const val CLOUD_GROW_TAU = 18f
    const val CLOUD_CLEAR_TAU = 26f
    const val WIND_TAU = 7f
    const val RAIN_BUILD_TAU = 4.5f
    const val RAIN_STOP_TAU = 6f
    const val RAIN_CLOUD_START = 0.86f
    const val RAIN_CLOUD_FULL = 0.98f

    private const val STEP_SECONDS = 0.25f
    private const val DRIFT_X = 0.026f
    private const val DRIFT_Y = 0.0085f

    var rain = 0f; private set
    var wind = 0.12f; private set
    var cloud = 0.12f; private set
    var cloudDriftX = 0f; private set
    var cloudDriftY = 0f; private set
    var kind = WorldWeather.Kind.CLEAR; private set
    private var initialized = false

    private data class State(
        var rain: Float = 0f,
        var wind: Float = 0.12f,
        var cloud: Float = 0.12f,
        var driftX: Float = 0f,
        var driftY: Float = 0f,
    )

    fun reset() {
        rain = 0f; wind = 0.12f; cloud = 0.12f
        cloudDriftX = 0f; cloudDriftY = 0f
        kind = WorldWeather.Kind.CLEAR; initialized = false
    }

    fun update(worldMillis: Long, dt: Float) {
        if (!initialized) {
            initialize(worldMillis)
            return
        }
        kind = WorldWeather.stateAt(worldMillis).kind
        val state = State(rain, wind, cloud, cloudDriftX, cloudDriftY)
        var remaining = dt.coerceIn(0f, 0.5f)
        while (remaining > 0f) {
            val step = min(remaining, STEP_SECONDS)
            advance(state, WorldWeather.stateAt(worldMillis), step)
            remaining -= step
        }
        publish(state)
    }

    private fun publish(state: State) {
        rain = state.rain
        wind = state.wind
        cloud = state.cloud
        cloudDriftX = state.driftX
        cloudDriftY = state.driftY
    }

    /**
     * Start at the same point of the weather cycle every time. One full cycle lets clouds left
     * over from the previous rain wash out, then the elapsed part of the current cycle gives the
     * state a player sees when joining mid-spell.
     */
    private fun initialize(worldMillis: Long) {
        val state = State()
        var time = 0L
        while (time < WorldWeather.CYCLE_MILLIS) {
            val stepMillis = min(250L, WorldWeather.CYCLE_MILLIS - time)
            advance(state, WorldWeather.stateAt(time), stepMillis / 1000f)
            time += stepMillis
        }
        val withinCycle = Math.floorMod(worldMillis, WorldWeather.CYCLE_MILLIS)
        time = 0L
        while (time < withinCycle) {
            val stepMillis = min(250L, withinCycle - time)
            advance(state, WorldWeather.stateAt(time), stepMillis / 1000f)
            time += stepMillis
        }
        publish(state)
        kind = WorldWeather.stateAt(worldMillis).kind
        initialized = true
    }

    private fun advance(state: State, target: WorldWeather.State, dt: Float) {
        if (dt <= 0f) return
        val cloudTau = if (target.cloud >= state.cloud) CLOUD_GROW_TAU else CLOUD_CLEAR_TAU
        state.cloud += (target.cloud - state.cloud) * (1f - exp(-dt / cloudTau))
        state.wind += (target.wind - state.wind) * (1f - exp(-dt / WIND_TAU))

        // Drizzle needs a thick, nearly closed cloud deck. Until it has gathered, the sky can
        // darken and lower the ceiling without producing a single rain streak.
        val cover = smoothstep(RAIN_CLOUD_START, RAIN_CLOUD_FULL, state.cloud)
        val rainTarget = target.rain * cover
        val rainTau = if (rainTarget >= state.rain) RAIN_BUILD_TAU else RAIN_STOP_TAU
        state.rain += (rainTarget - state.rain) * (1f - exp(-dt / rainTau))

        state.driftX += state.wind * DRIFT_X * dt
        state.driftY += state.wind * DRIFT_Y * dt
    }

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Mirrors sunVisibility() in common.glsl: direct sunlight is lost under cloud and rain. */
    fun sunVisibility(): Float {
        val clearOfCloud = 1f - smoothstep(0.45f, 0.82f, cloud)
        val clearOfRain = 1f - smoothstep(0.05f, 0.38f, rain)
        return clearOfCloud * clearOfRain
    }

    /** Deterministic visual fixture for render tests and art-direction previews. */
    internal fun setForTest(rain: Float, wind: Float, cloud: Float, driftX: Float = 0f, driftY: Float = 0f) {
        publish(State(rain, wind, cloud, driftX, driftY))
        initialized = true
    }
}
