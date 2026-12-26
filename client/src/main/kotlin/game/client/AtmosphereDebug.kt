package game.client

import game.shared.WeatherCycle
import game.shared.WeatherKind
import game.shared.WeatherState
import game.shared.WorldTime

/**
 * QA overrides, configured from JVM properties before the first world frame:
 *   -Dgame.debug.hour=18.5          freeze the sky clock at a time of day
 *   -Dgame.debug.timeMillis=123456  freeze at an exact deterministic world time
 *   -Dgame.debug.weather=RAIN       force CLEAR / CLOUDY / OVERCAST / RAIN (case-insensitive)
 * When no property is set the normal world clock and weather simulation are untouched.
 * Deterministic render tests can also set [frozenMillis] / [weatherOverride] directly.
 */
internal object AtmosphereDebug {
    @Volatile var frozenMillis: Long? = null
    @Volatile var weatherOverride: WeatherState? = null
    private var configured = false

    fun configureFromProperties() {
        if (configured) return
        configured = true
        System.getProperty("game.debug.hour")?.toFloatOrNull()?.let { hour ->
            frozenMillis = (hour.coerceIn(0f, 24f) * 60_000f).toLong() % WorldTime.DAY_MILLIS
        }
        System.getProperty("game.debug.timeMillis")?.toLongOrNull()?.let { frozenMillis = it }
        System.getProperty("game.debug.weather")?.trim()?.uppercase()?.let { name ->
            WeatherKind.entries.firstOrNull { it.name == name }?.let { weatherOverride = preset(it) }
        }
    }

    fun time(base: Long): Long = frozenMillis ?: base

    fun weather(millis: Long): WeatherState = weatherOverride ?: WeatherCycle.state(millis)

    fun preset(kind: WeatherKind): WeatherState = when (kind) {
        WeatherKind.CLEAR -> WeatherState(kind, 0f, 0f, 1f, 1f)
        WeatherKind.CLOUDY -> WeatherState(kind, 0.5f, 0f, 0.79f, 1f)
        WeatherKind.OVERCAST -> WeatherState(kind, 1f, 0f, 0.58f, 0f)
        WeatherKind.RAIN -> WeatherState(kind, 1f, 1f, 0.48f, 0f)
    }

    /** Restores the real clock (used by tests and interactive QA toggles). */
    fun reset() {
        frozenMillis = null
        weatherOverride = null
        configured = false
    }
}
