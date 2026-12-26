package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WetnessCycleTest {
    @Test fun rainSoaksAndPuddlesAppearOnlyAfterWetnessBuilds() {
        val rainEpoch = (0L until WeatherCycle.CYCLE_EPOCHS).first {
            WeatherCycle.kindAt(it) == WeatherKind.RAIN && WeatherCycle.kindAt(it - 1) == WeatherKind.OVERCAST
        }
        val rainTime = rainEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.TRANSITION_MILLIS + 60_000L
        val wet = WetnessCycle.state(rainTime)
        assertTrue(wet.wetness > 0.75f, "heavy rain should soak paving, was ${wet.wetness}")
        assertTrue(wet.puddle > 0.5f, "puddles should appear after soaking, was ${wet.puddle}")
        assertTrue(WetnessCycle.puddle(0.2f) == 0f)
        assertTrue(WetnessCycle.puddle(0.98f) > 0.95f)
        assertTrue(WetnessCycle.state(50000000L).wetness in 0f..1f)
        assertEquals(0f, WetnessCycle.state(0).wetness, 0.001f)
    }

    @Test fun dryingIsSlowerThanSoakingAndFullyDryEpochsHaveNoPuddles() {
        val rainEpoch = (0L until WeatherCycle.CYCLE_EPOCHS).first {
            WeatherCycle.kindAt(it) == WeatherKind.RAIN &&
                WeatherCycle.kindAt(it + 1) != WeatherKind.RAIN &&
                WeatherCycle.kindAt(it + 2) != WeatherKind.RAIN
        }
        val wetAtRainEnd = WetnessCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS + 78_000L).wetness
        val later = WetnessCycle.state(rainEpoch * WeatherCycle.PERIOD_MILLIS + WeatherCycle.PERIOD_MILLIS + 120_000L).wetness
        assertTrue(wetAtRainEnd > 0.7f)
        assertTrue(later < wetAtRainEnd, "after rain ends wetness should fall, not jump back up")
        // Find a stretch of at least seven dry epochs: an hour after rain, paving must be dry.
        val dryEpoch = (7L until WeatherCycle.CYCLE_EPOCHS).first { e ->
            (0L..6L).all { WeatherCycle.kindAt(e - it) != WeatherKind.RAIN }
        }
        val dry = WetnessCycle.state(dryEpoch * WeatherCycle.PERIOD_MILLIS + 60_000L)
        assertTrue(dry.wetness < 0.05f, "dry stretch should dry the ground, was ${dry.wetness}")
        assertEquals(0f, dry.puddle)
    }
}
