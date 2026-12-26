package game.shared

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class WeatherCycleTest {
    @Test fun dryWeatherNeverJumpsToRain() {
        var roll = 0f
        while (roll <= 1f) {
            assertNotEquals(WeatherKind.RAIN, WeatherCycle.nextKind(WeatherKind.CLEAR, roll))
            assertNotEquals(WeatherKind.RAIN, WeatherCycle.nextKind(WeatherKind.CLOUDY, roll))
            roll += 0.005f
        }
        for (epoch in 0L until WeatherCycle.CYCLE_EPOCHS * 2L) {
            if (WeatherCycle.kindAt(epoch + 1) == WeatherKind.RAIN) {
                assertEquals(WeatherKind.OVERCAST, WeatherCycle.kindAt(epoch), "rain must build from overcast")
            }
        }
    }

    @Test fun overcastHasExactlyThirtyPercentRainChance() {
        assertEquals(0.30f, WeatherCycle.RAIN_CHANCE)
        assertEquals(WeatherKind.RAIN, WeatherCycle.nextKind(WeatherKind.OVERCAST, 0f))
        assertEquals(WeatherKind.RAIN, WeatherCycle.nextKind(WeatherKind.OVERCAST, 0.299f))
        assertNotEquals(WeatherKind.RAIN, WeatherCycle.nextKind(WeatherKind.OVERCAST, 0.30f))
        assertNotEquals(WeatherKind.RAIN, WeatherCycle.nextKind(WeatherKind.OVERCAST, 0.9f))
        var rainTransitions = 0
        var overcastTransitions = 0
        for (epoch in 0L until WeatherCycle.CYCLE_EPOCHS.toLong()) {
            if (WeatherCycle.kindAt(epoch) == WeatherKind.OVERCAST) {
                overcastTransitions++
                if (WeatherCycle.kindAt(epoch + 1) == WeatherKind.RAIN) rainTransitions++
            }
        }
        assertTrue(overcastTransitions > 20)
        assertTrue(rainTransitions > 0)
        val ratio = rainTransitions.toDouble() / overcastTransitions
        assertTrue(ratio in 0.15..0.45, "rain transition ratio is $ratio")
    }

    @Test fun weatherPresetsHaveExpectedLightAndSunVisibility() {
        val clear = weatherAt(WeatherKind.CLEAR)
        val cloudy = weatherAt(WeatherKind.CLOUDY)
        val overcast = weatherAt(WeatherKind.OVERCAST)
        val rain = weatherAt(WeatherKind.RAIN)
        assertEquals(0f, clear.cloudCover, 0.001f)
        assertEquals(0f, clear.rainAmount, 0.001f)
        assertEquals(1f, clear.brightness, 0.001f)
        assertTrue(cloudy.cloudCover in 0.4f..0.6f)
        assertTrue(cloudy.brightness in clear.brightness - 0.35f..clear.brightness)
        assertEquals(1f, overcast.cloudCover, 0.001f)
        assertEquals(0f, overcast.rainAmount, 0.001f)
        assertTrue(overcast.brightness in 0.45f..0.7f)
        assertTrue(rain.rainAmount > 0.99f)
        assertTrue(rain.brightness < overcast.brightness)
        assertEquals(1f, clear.sunVisibility, 0.001f)
        assertEquals(0f, overcast.sunVisibility, 0.001f)
        assertEquals(0f, rain.sunVisibility, 0.001f)
    }

    private fun weatherAt(kind: WeatherKind): WeatherState {
        val epoch = (0L until WeatherCycle.CYCLE_EPOCHS).first { WeatherCycle.kindAt(it) == kind }
        return WeatherCycle.state(epoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS)
    }

    @Test fun transitionsAreSmoothAndFieldsStayInRange() {
        var previousCloud = 0f
        var previousRain = 0f
        var maxCloudStep = 0f
        var maxRainStep = 0f
        var previous: WeatherState? = null
        for (second in 0L until 600L) {
            val s = WeatherCycle.state(second * 1000L)
            assertTrue(s.cloudCover in 0f..1f)
            assertTrue(s.rainAmount in 0f..1f)
            assertTrue(s.brightness in 0.3f..1f)
            assertTrue(s.sunVisibility in 0f..1f)
            if (previous != null) {
                maxCloudStep = maxOf(maxCloudStep, abs(s.cloudCover - previousCloud))
                maxRainStep = maxOf(maxRainStep, abs(s.rainAmount - previousRain))
            }
            previousCloud = s.cloudCover
            previousRain = s.rainAmount
            previous = s
        }
        assertTrue(maxCloudStep < 0.12f, "cloud cover changed by $maxCloudStep in one second")
        assertTrue(maxRainStep < 0.12f, "rain changed by $maxRainStep in one second")
        // A rain epoch starts with rainAmount = 0 at the boundary, not a hard cut.
        val rainEpoch = (0L until WeatherCycle.CYCLE_EPOCHS).first {
            WeatherCycle.kindAt(it) == WeatherKind.RAIN && WeatherCycle.kindAt(it - 1) == WeatherKind.OVERCAST
        }
        val start = WeatherCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS)
        val middle = WeatherCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS / 2)
        val settled = WeatherCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS)
        assertTrue(start.rainAmount < 0.001f)
        assertTrue(middle.rainAmount in 0.05f..0.95f)
        assertTrue(settled.rainAmount > 0.99f)
        assertTrue(start.cloudCover > 0.99f, "rain builds behind already accumulated clouds")
    }
}
