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
        val frame = WorldSnapshot(1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f)), worldTimeMillis = 1234567)
        assertEquals(1234567, GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(frame)).worldTimeMillis)
        assertNull(GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f))))).worldTimeMillis)
    }
}
