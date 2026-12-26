package game.client

import game.shared.SkyCycle
import game.shared.WeatherKind
import game.shared.WorldTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AtmosphereDebugTest {
    @Test fun qaPropertiesControlHourAndWeather() {
        val oldHour = System.getProperty("game.debug.hour")
        val oldTime = System.getProperty("game.debug.timeMillis")
        val oldWeather = System.getProperty("game.debug.weather")
        try {
            AtmosphereDebug.reset()
            System.setProperty("game.debug.hour", "18.5")
            System.setProperty("game.debug.weather", "rain")
            AtmosphereDebug.configureFromProperties()
            val frozen = AtmosphereDebug.time(999_999_999L)
            assertEquals(18.5f * 60_000f, frozen.toFloat(), 1f)
            val sky = SkyCycle.state(frozen)
            assertTrue(sky.sunY < 0.1f, "18:30 should be a low evening sun")
            val weather = AtmosphereDebug.weather(123L)
            assertEquals(WeatherKind.RAIN, weather.kind)
            assertEquals(1f, weather.rainAmount)
            assertEquals(0f, weather.sunVisibility)
            assertEquals(frozen, AtmosphereDebug.time(555L))
        } finally {
            restore("game.debug.hour", oldHour)
            restore("game.debug.timeMillis", oldTime)
            restore("game.debug.weather", oldWeather)
            AtmosphereDebug.reset()
        }
    }

    @Test fun withoutOverridesTheRealClockIsUsed() {
        AtmosphereDebug.reset()
        val base = 1234567L
        assertEquals(base, AtmosphereDebug.time(base))
        assertTrue(AtmosphereDebug.weather(base).cloudCover in 0f..1f)
        assertEquals(WorldTime.DAY_MILLIS, 1_440_000L)
    }

    private fun restore(key: String, value: String?) {
        if (value == null) System.clearProperty(key) else System.setProperty(key, value)
    }
}
