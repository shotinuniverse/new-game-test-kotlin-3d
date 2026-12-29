package game.shared

import kotlin.test.Test
import kotlin.test.assertTrue

class CityRoutesTest {
    @Test fun routesHaveWalkableSegmentsAndRepeat() {
        for (route in CityRoutes.civilians + CityRoutes.guards) {
            assertTrue(route.distance > 1f, "Empty route at ${route.points}")
            for ((a,b) in route.points.zipWithNext()) assertTrue(CityRoutes.clearLine(a,b), "Blocked $a to $b")
            val first = route.sample(0.0).first
            assertTrue(CityBuildings.canStand(first.x,first.z))
            for (t in 0..300 step 3) {
                val p = route.sample(t.toDouble()).first
                assertTrue(CityBuildings.canStand(p.x,p.z), "Invalid position $p")
            }
        }
    }
}
