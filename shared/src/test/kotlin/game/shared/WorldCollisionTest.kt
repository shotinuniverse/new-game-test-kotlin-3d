package game.shared

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorldCollisionTest {
    @Test fun spatialIndexIncludesEveryPotentialOverlap() {
        for (solid in WorldCollision.obstacles) {
            for (x in listOf(solid.minX - 0.2f, solid.x, solid.maxX + 0.2f)) {
                for (z in listOf(solid.minZ - 0.2f, solid.z, solid.maxZ + 0.2f)) {
                    assertTrue(solid in WorldCollision.nearbyObstacles(x, z))
                }
            }
        }
    }

    @Test fun riverFeedsLakeAndPierStaysDry() {
        for (x in -Terrain.EXTENT..-14) {
            assertTrue(Terrain.height(x.toFloat(),Terrain.riverZ(x.toFloat())) < Terrain.WATER_LEVEL)
        }
        for (z in -18..-8) {
            assertTrue(Terrain.walkingHeight(-3f,z.toFloat()) > Terrain.WATER_LEVEL)
            assertFalse(WorldCollision.blocked(-3f,0.12f,z.toFloat()))
        }
    }

    @Test
    fun `lake has a walkable bed and trees block dry land away from spawn`() {
        val depth = Terrain.WATER_LEVEL - Terrain.height(-6f, -16f)
        assertTrue(depth in 0.5f..0.81f)
        assertEquals(Terrain.Biome.WATER, Terrain.biome(-6, -16))
        assertTrue(WorldCollision.trees.isNotEmpty())
        for (tree in WorldCollision.trees) {
            val y = Terrain.height(tree.x, tree.z)
            assertTrue(y > Terrain.WATER_LEVEL)
            assertTrue(tree.x * tree.x + tree.z * tree.z >= 81f)
            assertTrue(WorldCollision.blocked(tree.x, y, tree.z))
        }
    }

    @Test
    fun `vertical allowance is bounded across ascent and descent`() {
        for (rate in listOf(10, 30, 120)) {
            val budget = WorldCollision.PoseBudget()
            var y = 0f
            repeat(rate / 2) {
                y = WorldCollision.resolvePose(0f, y, 0f, 0f, 30f, 0f, 1f / rate, budget).second
            }
            assertEquals(WorldCollision.MAX_VERTICAL_SPEED / 2 + WorldCollision.POSE_SLACK, y, 0.001f)
            repeat(rate / 2) {
                y = WorldCollision.resolvePose(0f, y, 0f, 0f, 0f, 0f, 1f / rate, budget).second
            }
            assertEquals(WorldCollision.POSE_SLACK, y, 0.001f)
        }
    }

    @Test
    fun `spawn is free and the cubes stop a pose`() {
        assertFalse(WorldCollision.blocked(0f, 0f, 0f))
        assertTrue(WorldCollision.blocked(3f, 0f, -3f))
        assertTrue(WorldCollision.blocked(WorldCollision.MERCHANT.x, 0f, WorldCollision.MERCHANT.z))

        val (x, _, z) = WorldCollision.resolvePose(3f, 0f, -1.2f, 3f, 0f, -3f, 0.25f)
        assertEquals(3f, x, 0.001f)
        assertTrue(z < -1.5f && z > -2.15f, "Expected to stop at the cube face, z=$z")
        assertFalse(WorldCollision.blocked(x, 0f, z))
    }

    @Test
    fun `a pose cannot cross the map or outrun a sprint in one packet`() {
        val (x, y, z) = WorldCollision.resolvePose(0f, 0f, 0f, 99f, -99f, 40f, 5f)
        val horizontal = sqrt(x * x + z * z)
        val maxStep = WorldCollision.MAX_HORIZONTAL_SPEED * WorldCollision.POSE_BUDGET_SECONDS + WorldCollision.POSE_SLACK
        assertTrue(horizontal <= maxStep + 0.001f, "Moved $horizontal, budget $maxStep")
        assertTrue(kotlin.math.abs(y) <= WorldCollision.MAX_VERTICAL_SPEED * WorldCollision.POSE_BUDGET_SECONDS + WorldCollision.POSE_SLACK)
        assertTrue(x <= WorldCollision.MAP_LIMIT && z <= WorldCollision.MAP_LIMIT)
    }

    @Test
    fun `walking through the platform stops on the near side`() {
        val (_, _, z) = WorldCollision.resolvePose(3f, 0f, 6f, 3f, 0f, 0f, 0.25f)
        assertTrue(z > 3.4f, "Tunneled through the platform to z=$z")
    }
}
