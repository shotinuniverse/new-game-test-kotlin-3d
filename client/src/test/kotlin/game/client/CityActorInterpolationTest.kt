package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityActorInterpolationTest {
    @Test fun nearbyActorsInterpolateAndDistantCorrectionsSnap() {
        val near=interpolateCityActor(2500f,2500f,2502f,2500f,.5f)
        assertEquals(2501f,near.first)
        assertEquals(2500f,near.second)
        assertEquals(2508f to 2500f,interpolateCityActor(2500f,2500f,2508f,2500f,.1f))
    }

    @Test fun correctionAcrossSiteDoesNotCrossItsWall() {
        val a=game.shared.CitySites.lab.world(9f,51f)
        val b=game.shared.CitySites.lab.world(9f,45f)
        assertTrue(game.shared.CityBuildings.canStand(a.x,a.z))
        assertTrue(game.shared.CityBuildings.canStand(b.x,b.z))
        assertTrue(!game.shared.CityRoutes.clearLine(a,b))
        assertEquals(b.x to b.z,interpolateCityActor(a.x,a.z,b.x,b.z,.5f))
    }
}
