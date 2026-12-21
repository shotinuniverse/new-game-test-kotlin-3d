package game.client

import kotlin.test.*

class FootstepsTest {
    @Test fun cadenceDependsOnDistanceAndStopsInAir() {
        fun walk(steps: Int, delta: Float) = StepCadence().let { cadence ->
            (0 until steps).count { cadence.advance(delta,true,false) }
        }
        assertEquals(walk(100,0.1f),walk(200,0.05f))
        val cadence = StepCadence()
        repeat(100) { assertFalse(cadence.advance(0f,true,false)) }
        assertFalse(cadence.advance(1f,false,false))
        assertFalse(cadence.advance(0.2f,true,false))
        assertFalse(cadence.advance(20f,true,false))
        assertFalse(cadence.advance(0.2f,true,false))
    }
    @Test fun surfacesMatchPierRoadAndWilderness() {
        assertEquals(StepSurface.WOOD,Footsteps.surface(-3f,-12f))
        assertEquals(StepSurface.STONE,Footsteps.surface(0f,30f))
        assertEquals(StepSurface.EARTH,Footsteps.surface(25f,0f))
        val variants = StepSurface.entries.map { Footsteps.pcm(it,false).contentHashCode() }
        assertEquals(3,variants.distinct().size)
    }
}
