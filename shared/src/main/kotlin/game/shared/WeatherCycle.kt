package game.shared

enum class WeatherKind { CLEAR, CLOUDY, OVERCAST, RAIN }

data class WeatherState(
    /** Target weather of the current epoch. */
    val kind: WeatherKind,
    val cloudCover: Float,
    val rainAmount: Float,
    /** Relative daylight after cloud and rain attenuation, 1 = bright clear day. */
    val brightness: Float,
    /** How much the sun/moon discs are allowed to show through the weather, 0..1. */
    val sunVisibility: Float,
)

/**
 * Deterministic, purely time based weather.
 *
 * Every [PERIOD_MILLIS] the next weather is chosen from the current one; the first
 * [TRANSITION_MILLIS] blend cloud cover and rain smoothly. Rain is only ever chosen from
 * OVERCAST and has an exact [RAIN_CHANCE] (30%) probability per transition. A clear or
 * merely cloudy state can never jump straight to rain: it must go through OVERCAST first.
 */
object WeatherCycle {
    const val PERIOD_MILLIS = 90_000L
    const val TRANSITION_MILLIS = 18_000L
    const val RAIN_CHANCE = 0.30f
    const val CYCLE_EPOCHS = 512

    private var seedState = 0x9E3779B97F4A7C15UL

    private fun nextRandomUnit(): Float {
        // xorshift64*; deterministic sequence, no platform-specific java.util.Random needed.
        var x = seedState
        x = x xor (x shr 12)
        x = x xor (x shl 25)
        x = x xor (x shr 27)
        seedState = x
        val z = x * 2685821657736338717UL
        return ((z shr 11).toLong().toDouble() / (1L shl 53).toDouble()).toFloat()
    }

    /** Pure transition rule; public so tests can check every probability boundary. */
    fun nextKind(previous: WeatherKind, roll: Float): WeatherKind = when (previous) {
        WeatherKind.CLEAR -> if (roll < 0.58f) WeatherKind.CLOUDY else WeatherKind.CLEAR
        WeatherKind.CLOUDY -> when {
            roll < 0.42f -> WeatherKind.OVERCAST
            roll < 0.72f -> WeatherKind.CLEAR
            else -> WeatherKind.CLOUDY
        }
        WeatherKind.OVERCAST -> when {
            roll < RAIN_CHANCE -> WeatherKind.RAIN
            roll < 0.68f -> WeatherKind.CLOUDY
            else -> WeatherKind.OVERCAST
        }
        WeatherKind.RAIN -> if (roll < 0.58f) WeatherKind.OVERCAST else WeatherKind.CLOUDY
    }

    private val sequence: Array<WeatherKind> = buildSequence()

    private fun buildSequence(): Array<WeatherKind> {
        seedState = 0x9E3779B97F4A7C15UL
        val result = ArrayList<WeatherKind>(CYCLE_EPOCHS)
        var previous = WeatherKind.CLEAR
        repeat(CYCLE_EPOCHS) {
            result += previous
            previous = nextKind(previous, nextRandomUnit())
        }
        // The next transition after the last epoch wraps to index 0 (CLEAR): ending rain or
        // overcast into clear is always allowed, so no invalid jump is introduced.
        return result.toTypedArray()
    }

    fun kindAt(epoch: Long): WeatherKind = sequence[Math.floorMod(epoch, CYCLE_EPOCHS.toLong()).toInt()]

    fun state(millis: Long): WeatherState {
        val epoch = Math.floorDiv(millis, PERIOD_MILLIS)
        val from = kindAt(epoch - 1)
        val to = kindAt(epoch)
        val inPeriod = Math.floorMod(millis, PERIOD_MILLIS).toFloat()
        val t = (inPeriod / TRANSITION_MILLIS).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val a = target(from)
        val b = target(to)
        val cloud = a.cloudCover + (b.cloudCover - a.cloudCover) * t
        val rain = a.rainAmount + (b.rainAmount - a.rainAmount) * t
        return WeatherState(
            kind = to,
            cloudCover = cloud,
            rainAmount = rain,
            brightness = (1f - 0.42f * cloud - 0.10f * rain).coerceIn(0.30f, 1f),
            sunVisibility = 1f - smooth(0.55f, 0.92f, cloud),
        )
    }

    fun sunVisibility(cloudCover: Float): Float = 1f - smooth(0.55f, 0.92f, cloudCover)

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private data class Target(val cloudCover: Float, val rainAmount: Float, val brightness: Float)

    private fun target(kind: WeatherKind): Target = when (kind) {
        WeatherKind.CLEAR -> Target(0f, 0f, 1f)
        WeatherKind.CLOUDY -> Target(0.50f, 0f, 0.79f)
        WeatherKind.OVERCAST -> Target(1f, 0f, 0.58f)
        WeatherKind.RAIN -> Target(1f, 1f, 0.48f)
    }
}
