package game.shared

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CityBuildingsTest {
    @Test fun readsFootprintsFromSharedChunks() {
        assertTrue(CityBuildings.blocked(15.2842f,44.3762f))
        assertTrue(CityBuildings.blocked(-61.373f,4.3773f))
        assertFalse(CityBuildings.blocked(8000f,8000f))
    }

    @Test fun waterIsExcludedFromWalking() {
        val river = CityTerrain.rivers.first()
        val point = river.points[1]
        if (CityTerrain.isWater(point.x,point.z)) {
            assertFalse(CityBuildings.canStand(point.x,point.z))
        }
    }
}
