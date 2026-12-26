package game.shared

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SkyCycleTest {
    private fun len(a: FloatArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])

    @Test fun sunRisesInTheEastCulminatesAtNoonAndSetsInTheWest() {
        val sunrise = SkyCycle.sunDirection(6L * 60_000)
        val noon = SkyCycle.sunDirection(12L * 60_000)
        val sunset = SkyCycle.sunDirection(18L * 60_000)
        val midnight = SkyCycle.sunDirection(0)
        assertTrue(sunrise[0] > 0.99f && abs(sunrise[1]) < 0.001f, "sunrise must be east")
        assertTrue(noon[1] > 0.9f, "sun must be high at noon")
        assertTrue(sunset[0] < -0.99f && abs(sunset[1]) < 0.001f, "sunset must be west")
        assertTrue(midnight[1] < -0.9f, "sun must be below the horizon at midnight")
        for (time in 0L until WorldTime.DAY_MILLIS step 7_000) {
            assertEquals(1f, len(SkyCycle.sunDirection(time)), 0.0001f)
            assertEquals(1f, len(SkyCycle.moonDirection(time)), 0.0001f)
        }
    }

    @Test fun sunIsAboveHorizonOnlyDuringDay() {
        for (minute in 0 until 24 * 60) {
            val time = minute.toLong() * (WorldTime.DAY_MILLIS / (24 * 60))
            val hour = minute / 60f
            val up = SkyCycle.sunDirection(time)[1] > 0f
            assertEquals(hour > 6f && hour < 18f, up, "sun altitude at $hour h")
        }
    }

    @Test fun synodicCycleHasNewFullAndIntermediatePhases() {
        assertEquals(0f, SkyCycle.moonPhase(0), 0.0001f)
        assertEquals(0.5f, SkyCycle.moonPhase(SkyCycle.FULL_MOON_MILLIS), 0.0001f)
        assertEquals(0f, SkyCycle.moonPhase(SkyCycle.SYNODIC_MONTH_MILLIS), 0.0001f)
        val quarter = SkyCycle.SYNODIC_MONTH_MILLIS / 4
        assertEquals(0.25f, SkyCycle.moonPhase(quarter), 0.0001f)
        assertEquals(0.75f, SkyCycle.moonPhase(quarter * 3), 0.0001f)
        assertEquals(MoonPhase.NEW, SkyCycle.moonPhaseName(0f))
        assertEquals(MoonPhase.WAXING_CRESCENT, SkyCycle.moonPhaseName(0.1f))
        assertEquals(MoonPhase.FIRST_QUARTER, SkyCycle.moonPhaseName(0.25f))
        assertEquals(MoonPhase.WAXING_GIBBOUS, SkyCycle.moonPhaseName(0.37f))
        assertEquals(MoonPhase.FULL, SkyCycle.moonPhaseName(0.5f))
        assertEquals(MoonPhase.WANING_GIBBOUS, SkyCycle.moonPhaseName(0.63f))
        assertEquals(MoonPhase.LAST_QUARTER, SkyCycle.moonPhaseName(0.75f))
        assertEquals(MoonPhase.WANING_CRESCENT, SkyCycle.moonPhaseName(0.9f))
        assertEquals(0f, SkyCycle.moonIllumination(0f), 0.0001f)
        assertEquals(1f, SkyCycle.moonIllumination(0.5f), 0.0001f)
        assertEquals(0.5f, SkyCycle.moonIllumination(0.25f), 0.0001f)
        assertEquals(0.5f, SkyCycle.moonIllumination(0.75f), 0.0001f)
    }

    @Test fun sunAndMoonNeverShareTheVisibleSky() {
        for (minute in 0L until SkyCycle.SYNODIC_MONTH_MILLIS / 60_000 step 7) {
            val time = minute * 60_000
            if (SkyCycle.moonVisible(time)) {
                assertTrue(SkyCycle.sunDirection(time)[1] <= 0f, "moon visible while sun is up at $time")
                assertTrue(SkyCycle.moonDirection(time)[1] > 0f)
                assertTrue(SkyCycle.moonIllumination(SkyCycle.moonPhase(time)) > 0.01f)
            }
        }
    }

    @Test fun fullMoonCulminatesAtMidnightAndNewMoonIsInvisible() {
        assertTrue(SkyCycle.moonVisible(SkyCycle.FULL_MOON_MILLIS))
        assertFalse(SkyCycle.moonVisible(0))
        assertTrue(SkyCycle.moonDirection(SkyCycle.FULL_MOON_MILLIS)[1] > 0.9f)
        // At full moon the illuminated side faces Earth exactly (opposite the sun).
        val sun = SkyCycle.sunDirection(SkyCycle.FULL_MOON_MILLIS)
        val moon = SkyCycle.moonDirection(SkyCycle.FULL_MOON_MILLIS)
        assertTrue(sun[0] * moon[0] + sun[1] * moon[1] + sun[2] * moon[2] < -0.99f)
        val state = SkyCycle.state(SkyCycle.FULL_MOON_MILLIS)
        assertEquals(MoonPhase.FULL, state.moonQuarter)
        assertEquals(WorldTime.daylight(SkyCycle.FULL_MOON_MILLIS), state.daylight)
        assertTrue(state.daylight < 0.01f)
    }
}
