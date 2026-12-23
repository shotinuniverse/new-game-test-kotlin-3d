package game.client

import game.shared.WorldWeather
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeatherCycleTest {
    private fun at(millis: Long) {
        WeatherCycle.reset()
        WeatherCycle.update(millis, 1f)
    }

    private fun advance(startMillis: Long, seconds: Float): Long {
        var millis = startMillis
        var left = seconds
        while (left > 0f) {
            val dt = minOf(left, 0.25f)
            millis += (dt * 1000f).toLong()
            WeatherCycle.update(millis, dt)
            left -= dt
        }
        return millis
    }

    @Test fun rainWaitsUntilCloudDeckHasGathered() {
        try {
            // Exactly at the CLEAR -> WIND -> RAIN boundary after the periodic pre-roll.
            at(2 * WorldWeather.PERIOD_MILLIS)
            assertEquals(WorldWeather.Kind.RAIN, WeatherCycle.kind)
            assertTrue(WeatherCycle.rain < 0.01f, "First drops must not start with the spell")
            val cloudAtBoundary = WeatherCycle.cloud
            assertTrue(cloudAtBoundary in 0.45f..0.75f, "Wind has already gathered a partial deck")

            advance(2 * WorldWeather.PERIOD_MILLIS, 15f)
            assertTrue(WeatherCycle.rain < 0.01f, "Cloud build-up phase must stay dry")
            assertTrue(WeatherCycle.cloud > cloudAtBoundary + 0.15f, "Clouds keep accumulating first")
            assertTrue(WeatherCycle.sunVisibility() < 0.5f, "The sun is already veiled by the deck")

            advance(2 * WorldWeather.PERIOD_MILLIS + 15_000, 20f)
            assertTrue(WeatherCycle.rain > 0.2f, "Rain starts only after the thick deck has formed")
            assertTrue(WeatherCycle.cloud > WeatherCycle.RAIN_CLOUD_START)
            assertEquals(0f, WeatherCycle.sunVisibility(), 0.01f, "No direct sun during rain")
        } finally {
            WeatherCycle.reset()
        }
    }

    @Test fun clearingStopsRainBeforeCloudsBreakUp() {
        try {
            val boundary = 3 * WorldWeather.PERIOD_MILLIS
            at(boundary)
            assertTrue(WeatherCycle.rain > 0.8f && WeatherCycle.cloud > 0.95f)
            advance(boundary, 15f)
            assertTrue(WeatherCycle.rain < 0.12f, "Drizzle should taper off quickly after rain ends")
            assertTrue(WeatherCycle.cloud > 0.55f, "Cloud cover lingers after the rain stops")
            advance(boundary + 15_000, 35f)
            assertTrue(WeatherCycle.rain < 0.01f)
            assertTrue(WeatherCycle.cloud < 0.32f, "Clouds break up gradually, not in one frame")
        } finally {
            WeatherCycle.reset()
        }
    }

    @Test fun preRollMatchesAContinuouslyRunningCycle() {
        try {
            at(135_000L)
            val preview = listOf(WeatherCycle.rain, WeatherCycle.wind, WeatherCycle.cloud)
            at(0L)
            advance(0L, 135f)
            assertEquals(preview[0], WeatherCycle.rain, 0.001f)
            assertEquals(preview[1], WeatherCycle.wind, 0.001f)
            assertEquals(preview[2], WeatherCycle.cloud, 0.001f)
        } finally {
            WeatherCycle.reset()
        }
    }

    @Test fun windAcceleratesCloudsWithoutJumpingTheNoiseField() {
        try {
            at(100_000L)
            val start = WeatherCycle.cloudDriftX to WeatherCycle.cloudDriftY
            advance(100_000L, 2f)
            val moved = WeatherCycle.cloudDriftX to WeatherCycle.cloudDriftY
            val first = kotlin.math.hypot(moved.first - start.first, moved.second - start.second)
            assertTrue(first > 0f, "Wind should move cloud drift")
            assertTrue(first < 0.08f, "A gust must not teleport clouds in two seconds")
            advance(102_000L, 2f)
            val next = WeatherCycle.cloudDriftX to WeatherCycle.cloudDriftY
            val second = kotlin.math.hypot(next.first - moved.first, next.second - moved.second)
            assertTrue(second in first * 0.85f..first * 1.15f, "Drift integrates smoothly between frames")
        } finally {
            WeatherCycle.reset()
        }
    }
}
