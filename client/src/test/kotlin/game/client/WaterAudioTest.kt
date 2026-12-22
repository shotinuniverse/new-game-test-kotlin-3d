package game.client

import game.shared.Terrain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WaterAudioTest {
    @Test
    fun `water starts at the surface and the lake ambience fades with distance`() {
        assertFalse(WaterAudio.inWater(-8f, Terrain.WATER_LEVEL, -22f))
        assertTrue(WaterAudio.inWater(-8f, Terrain.WATER_LEVEL - 0.01f, -22f))
        assertTrue(Terrain.height(-8f, -22f) < Terrain.WATER_LEVEL)
        assertEquals(1f, WaterAudio.lakeProximity(-8f, -22f))
        assertEquals(0f, WaterAudio.lakeProximity(0f, 0f))
        assertEquals(0f, WaterAudio.lakeProximity(40f, 40f))
        assertTrue(WaterAudio.lakeProximity(-8f, -9f) in 0.01f..0.99f)
    }
}
