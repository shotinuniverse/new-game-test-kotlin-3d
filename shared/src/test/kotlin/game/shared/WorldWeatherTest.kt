package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorldWeatherTest {
    @Test fun clearWindAndRainFollowTheWorldClock() {
        val p = WorldWeather.PERIOD_MILLIS
        val clear = WorldWeather.stateAt(0)
        val wind = WorldWeather.stateAt(p)
        val rain = WorldWeather.stateAt(2 * p)
        assertEquals(WorldWeather.Kind.CLEAR, clear.kind)
        assertEquals(WorldWeather.Kind.WIND, wind.kind)
        assertEquals(WorldWeather.Kind.RAIN, rain.kind)
        assertTrue(clear.rain == 0f && wind.rain == 0f && rain.rain == 1f)
        assertTrue(wind.wind > clear.wind && wind.wind >= rain.wind)
        assertTrue(rain.cloud > wind.cloud && wind.cloud > clear.cloud)
        assertEquals(3 * p, WorldWeather.CYCLE_MILLIS)
        assertEquals(clear, WorldWeather.stateAt(3 * p), "weather repeats every three spells")
        // Half-period sampling walks through every kind instead of skipping any.
        val kinds = (0 until 6).map { WorldWeather.stateAt(it * p / 2).kind }.toSet()
        assertEquals(WorldWeather.Kind.entries.toSet(), kinds, "smooth boundary windows expose all three kinds")
    }
}
