package game.shared

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CreepNavigationTest {
    @Test fun routesAroundCubeInBothDirections() {
        val route = CreepNavigation()
        var x = 1.5f
        var z = -3f
        assertFalse(route.canReach(x,z,4.5f,z))
        for (target in listOf(4.5f,1.5f)) {
            repeat(100) {
                val (nextX,nextZ) = route.step(x,z,target,-3f,0.1f)
                assertTrue(hypot(nextX-x,nextZ-z) <= 0.10001f)
                assertFalse(WorldCollision.blocked(nextX,Terrain.height(nextX,nextZ),nextZ))
                x = nextX
                z = nextZ
            }
            assertTrue(hypot(x-target,z+3f) < 0.05f)
        }
    }
}
