package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityMovementTest {
    @Test fun limitsMovementAndDoesNotRefreshSlackForEveryPacket() {
        val budget = WorldCollision.PoseBudget()
        val start = 2500f
        val y = CityTerrain.walkingHeight(start,start)
        val first = CityMovement.resolvePose(start,y,start,start+10f,y,start,0f,budget)
        assertTrue(first.first-start <= WorldCollision.POSE_SLACK + .001f)
        val second = CityMovement.resolvePose(first.first,first.second,first.third,start+10f,y,start,0f,budget)
        assertTrue(second.first-first.first < .001f)
    }

    @Test fun rejectsNonFiniteAndStopsAtWalls() {
        val p = CitySites.lab.world(9f,48f)
        val start = CitySites.lab.world(9f,51f)
        val y = CityTerrain.walkingHeight(start.x,start.z)
        val bad = CityMovement.resolvePose(start.x,y,start.z,Float.NaN,y,p.z,.25f)
        assertEquals(Triple(start.x,y,start.z),bad)
        val result = CityMovement.resolvePose(start.x,y,start.z,p.x,y,p.z,.25f,
            maxHorizontalSpeed = 30f)
        assertTrue(CityBuildings.canStand(result.first,result.third))
        assertTrue(kotlin.math.hypot(result.first-p.x,result.third-p.z) > .1f)
    }
}
