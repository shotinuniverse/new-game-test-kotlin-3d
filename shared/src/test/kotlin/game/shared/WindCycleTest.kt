package game.shared

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WindCycleTest {
    private val clear = WeatherState(WeatherKind.CLEAR, 0f, 0f, 1f, 1f)
    private val overcast = WeatherState(WeatherKind.OVERCAST, 1f, 0f, 0.58f, 0f)
    private val rain = WeatherState(WeatherKind.RAIN, 1f, 1f, 0.48f, 0f)

    @Test fun windIsDeterministicUnitAndWeatherAmplified() {
        val a = WindCycle.state(123_456L, clear)
        val b = WindCycle.state(123_456L, clear)
        assertEquals(a, b)
        assertEquals(1f, hypot(a.directionX, a.directionZ), 0.001f)
        assertTrue(a.strength in 0.04f..1.15f)
        val over = WindCycle.state(123_456L, overcast)
        val wet = WindCycle.state(123_456L, rain)
        assertTrue(over.strength > a.strength)
        assertTrue(wet.strength > over.strength)
        assertTrue(abs(wet.vectorX - wet.directionX * wet.strength) < 0.0001f)
    }

    @Test fun gustsAreSmoothAndZeroWindIsStill() {
        var previous = WindCycle.state(0, clear)
        for (second in 1L..2000L) {
            val s = WindCycle.state(second * 1000L, clear)
            assertTrue(abs(s.directionX - previous.directionX) < 0.02f)
            assertTrue(abs(s.directionZ - previous.directionZ) < 0.02f)
            assertTrue(abs(s.strength - previous.strength) < 0.5f)
            previous = s
        }
        val still = WindCycle.state(0f, 1f, 0f)
        assertEquals(0f, still.vectorX)
        assertEquals(0f, still.vectorZ)
    }

    @Test fun cloudDriftNeverReversesOrJitters() {
        var previous = WindCycle.cloudOffset(0f)
        for (i in 1..6000) {
            val next = WindCycle.cloudOffset(i * 0.1f)
            assertTrue(next[0] > previous[0], "cloud X drift reversed at ${i * 0.1f}s")
            assertTrue(next[1] > previous[1], "cloud Z drift reversed at ${i * 0.1f}s")
            previous = next
        }
    }
}
