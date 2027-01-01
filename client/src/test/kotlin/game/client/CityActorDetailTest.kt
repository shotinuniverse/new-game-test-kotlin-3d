package game.client

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CityActorDetailTest {
    @Test fun footprintChecksIntermediateAndNegativeChunks() {
        val visited=mutableSetOf<CityKey>()
        assertFalse(CityActorDetail.areaLoaded(-70f,-2f,70f,2f) { x,z ->
            val key=CityKey.at(x,z)
            visited.add(key)
            key!=CityKey(0,0)
        })
        assertTrue(CityKey(-2,-1) in visited)
        assertTrue(CityActorDetail.areaLoaded(-70f,-2f,70f,2f) { _,_ -> true })
    }

    @Test fun detailUsesHysteresis() {
        assertFalse(CityActorDetail.full(false,18f,18f))
        assertTrue(CityActorDetail.full(true,18f,18f))
        assertTrue(CityActorDetail.full(false,15f,18f))
        assertFalse(CityActorDetail.full(true,21f,18f))
    }
}
