package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.math.abs

class CityTerrainTest {
    @Test fun waterwaysHaveContinuousBanks() {
        assertEquals(5, CityTerrain.rivers.size)
        for (river in CityTerrain.rivers) {
            val a = river.points[0]
            val b = river.points[1]
            val x = (a.x+b.x)/2
            val z = (a.z+b.z)/2
            assertTrue(CityTerrain.height(x,z) < CityTerrain.WATER_LEVEL)
            assertTrue(CityTerrain.isWater(x,z) ||
                CityTerrain.bridges.any { it.edgeDistance(x,z) <= 0f })
        }
        for (z in -600..700 step 17) {
            val x = -64f
            assertTrue(abs(CityTerrain.height(x-.001f,z.toFloat()) -
                CityTerrain.height(x+.001f,z.toFloat())) < .01f)
        }
    }

    @Test fun decksAreWalkable() {
        assertEquals(14, CityTerrain.bridges.size)
        for (bridge in CityTerrain.bridges) {
            assertTrue(CityTerrain.walkingHeight(bridge.x,bridge.z) >= CityTerrain.DECK_HEIGHT)
            assertFalse(CityTerrain.isWater(bridge.x,bridge.z))
        }
    }

    @Test fun bridgeDecksAndApproachesConnectToWalkableGround() {
        val blocked = mutableListOf<String>()
        for ((index, bridge) in CityTerrain.bridges.withIndex()) {
            val alongX = bridge.width > bridge.depth
            val half = (if (alongX) bridge.width else bridge.depth) / 2f
            for (step in 0..(2f * half + 4f).toInt()) {
                val distance = -half-2f+step
                val x = bridge.x + if (alongX) distance else 0f
                val z = bridge.z + if (alongX) 0f else distance
                if (!CityBuildings.canStand(x,z))
                    blocked += "$index:$x,$z water=${CityTerrain.isWater(x,z)} wall=${CityBuildings.blocked(x,z)}"
                assertTrue(CityTerrain.walkingHeight(x,z).isFinite())
            }
        }
        assertTrue(blocked.isEmpty(), blocked.joinToString())
    }
}
