package game.shared

import kotlin.test.*

class WorldTimeTest {
    @Test fun smoothPeriodicLightingAndSnapshotClock() {
        assertEquals(0f, WorldTime.daylight(0))
        assertEquals(1f, WorldTime.daylight(WorldTime.DAY_MILLIS / 2))
        assertEquals(WorldTime.daylight(40000), WorldTime.daylight(WorldTime.DAY_MILLIS + 40000))
        for (time in 0L..WorldTime.DAY_MILLIS step 1000) {
            assertTrue(WorldTime.daylight(time) in 0f..1f)
            assertTrue(kotlin.math.abs(WorldTime.daylight(time + 1000) - WorldTime.daylight(time)) < 0.02f)
        }
        val frame = WorldSnapshot(1, emptyList(), worldTimeMillis = 1234567)
        assertEquals(1234567, GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(frame)).worldTimeMillis)
        assertNull(GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(WorldSnapshot(1,emptyList()))).worldTimeMillis)
    }

    @Test fun sunRisesSetsAndMoonRunsThroughAllPhases() {
        val day = WorldTime.DAY_MILLIS
        val sunrise = WorldTime.sunDirection(day * 6 / 24)
        val noon = WorldTime.sunDirection(day / 2)
        val sunset = WorldTime.sunDirection(day * 18 / 24)
        val midnight = WorldTime.sunDirection(0)
        assertTrue(sunrise.y in -0.02f..0.02f && sunrise.x > 0.5f, "sunrise should sit on the eastern horizon")
        assertTrue(noon.y > 0.6f && kotlin.math.abs(noon.x) < 0.05f, "noon sun should be high in the sky")
        assertTrue(sunset.y in -0.02f..0.02f && sunset.x < -0.5f, "sunset should sit on the western horizon")
        assertTrue(midnight.y < -0.5f, "midnight sun should be below the horizon")

        val phases = mutableListOf<Float>()
        for (i in 0..800) phases += WorldTime.moonPhase((i * day / 100.0).toLong())
        assertTrue(phases.any { it < 0.03f }, "new moon must occur")
        assertTrue(phases.any { it > 0.97f }, "cycle must return to new moon")
        assertTrue(phases.any { kotlin.math.abs(it - 0.25f) < 0.01f }, "first quarter / waxing half moon must occur")
        assertTrue(phases.any { kotlin.math.abs(it - 0.5f) < 0.01f }, "full moon must occur")
        assertTrue(phases.any { kotlin.math.abs(it - 0.75f) < 0.01f }, "last quarter / waning half moon must occur")

        // Full moon is opposite the sun: at local midnight it rides high while the sun is down.
        val fullMoon = (1.12 * day).toLong()
        assertTrue(kotlin.math.abs(WorldTime.moonPhase(fullMoon) - 0.5f) < 0.01f)
        assertTrue(WorldTime.sunDirection(fullMoon).y < -0.2f)
        assertTrue(WorldTime.moonDirection(fullMoon).y > 0.35f)
        // New moon travels with the sun and is below the horizon at night.
        val newMoon = (5.12 * day).toLong()
        assertTrue(WorldTime.moonPhase(newMoon) < 0.01f || WorldTime.moonPhase(newMoon) > 0.99f)
        assertTrue(WorldTime.moonDirection(newMoon).y < -0.2f)
    }
}
