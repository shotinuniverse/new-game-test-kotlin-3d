package game.shared

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

enum class MoonPhase(val label: String) {
    NEW("новолуние"),
    WAXING_CRESCENT("растущий серп"),
    FIRST_QUARTER("первая четверть"),
    WAXING_GIBBOUS("растущая луна"),
    FULL("полнолуние"),
    WANING_GIBBOUS("убывающая луна"),
    LAST_QUARTER("последняя четверть"),
    WANING_CRESCENT("убывающий серп"),
}

/** Everything the sky, light and tests need for one world-time instant. */
data class SkyState(
    val millis: Long,
    val hour: Float,
    val sunX: Float, val sunY: Float, val sunZ: Float,
    val moonX: Float, val moonY: Float, val moonZ: Float,
    /** 0 = new moon, 0.25 = first quarter, 0.5 = full moon, 0.75 = last quarter. */
    val moonPhase: Float,
    /** Fraction of the lunar disc illuminated by the sun, 0..1. */
    val moonIllumination: Float,
    val moonQuarter: MoonPhase,
    val moonVisible: Boolean,
    val daylight: Float,
) {
    val sunUp: Boolean get() = sunY > 0f
}

/**
 * Deterministic astronomy for the fantasy sky.
 *
 * The day lasts [WorldTime.DAY_MILLIS]; the synodic month is exactly 30 game days so that
 * every new moon falls at midnight and every full moon at midnight 15 days later. The sun
 * orbits in a plane tilted 18 degrees towards -Z: at 06:00 it rises at +X (east), at noon
 * it stands high, at 18:00 it sets at -X (west). The moon lives on the same ecliptic and
 * is shifted by the current lunar phase relative to the sun: new moon sits on the sun
 * (invisible at night), full moon is opposite it and culminates at midnight.
 */
object SkyCycle {
    const val SYNODIC_DAYS = 30L
    const val SYNODIC_MONTH_MILLIS = SYNODIC_DAYS * WorldTime.DAY_MILLIS
    const val FULL_MOON_MILLIS = WorldTime.DAY_MILLIS * (SYNODIC_DAYS / 2)

    private const val TILT_Y = 0.95f
    private const val TILT_Z = 0.30f

    private fun normalizedDirection(angle: Double): FloatArray {
        val x = cos(angle).toFloat()
        // Snap the 06:00/18:00 horizon crossings to exact y=0 (sin(PI) is not exactly zero).
        val sinA = if (abs(sin(angle)) < 1e-7) 0.0 else sin(angle)
        val y = (sinA * TILT_Y).toFloat()
        val z = (-sinA * TILT_Z).toFloat()
        val len = sqrt(x * x + y * y + z * z)
        return floatArrayOf(x / len, y / len, z / len)
    }

    private fun sunAngle(millis: Long): Double {
        val hour = WorldTime.hour(millis)
        return (hour - 6.0) / 24.0 * 2.0 * PI
    }

    fun sunDirection(millis: Long): FloatArray = normalizedDirection(sunAngle(millis))

    /** 0..1 across the 30-day synodic month. */
    fun moonPhase(millis: Long): Float {
        val wrapped = Math.floorMod(millis, SYNODIC_MONTH_MILLIS)
        return wrapped.toDouble().div(SYNODIC_MONTH_MILLIS).toFloat()
    }

    fun moonIllumination(phase: Float): Float =
        ((1.0 - cos(2.0 * PI * phase)) * 0.5).toFloat().coerceIn(0f, 1f)

    fun moonPhaseName(phase: Float): MoonPhase {
        val p = phase - floor(phase)
        return when {
            p < 0.02f || p >= 0.98f -> MoonPhase.NEW
            p < 0.23f -> MoonPhase.WAXING_CRESCENT
            p < 0.27f -> MoonPhase.FIRST_QUARTER
            p < 0.48f -> MoonPhase.WAXING_GIBBOUS
            p < 0.52f -> MoonPhase.FULL
            p < 0.73f -> MoonPhase.WANING_GIBBOUS
            p < 0.77f -> MoonPhase.LAST_QUARTER
            else -> MoonPhase.WANING_CRESCENT
        }
    }

    fun moonDirection(millis: Long): FloatArray {
        val phase = moonPhase(millis)
        return normalizedDirection(sunAngle(millis) + phase * 2.0 * PI)
    }

    /** The moon is never painted while the sun is above the horizon. */
    fun moonVisible(millis: Long): Boolean {
        val sun = sunDirection(millis)
        if (sun[1] > 0f) return false
        val moon = moonDirection(millis)
        return moon[1] > 0.015f && moonIllumination(moonPhase(millis)) > 0.012f
    }

    fun state(millis: Long): SkyState {
        val sun = sunDirection(millis)
        val moon = moonDirection(millis)
        val phase = moonPhase(millis)
        return SkyState(
            millis = millis,
            hour = WorldTime.hour(millis).toFloat(),
            sunX = sun[0], sunY = sun[1], sunZ = sun[2],
            moonX = moon[0], moonY = moon[1], moonZ = moon[2],
            moonPhase = phase,
            moonIllumination = moonIllumination(phase),
            moonQuarter = moonPhaseName(phase),
            moonVisible = moonVisible(millis),
            daylight = WorldTime.daylight(millis),
        )
    }
}
