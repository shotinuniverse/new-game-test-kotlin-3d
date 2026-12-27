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
    fun `creep and bandit spawns are free and bandit can leave its spawn`() {
        for (spawn in CreepCamp.slots + Flintlock.bandit) {
            val y = Terrain.walkingHeight(spawn.x, spawn.z)
            assertFalse(
                WorldCollision.blocked(spawn.x, y, spawn.z),
                "Spawn ${spawn.id} at ${spawn.x},${spawn.z} overlaps an obstacle",
            )
        }
        val bandit = Flintlock.bandit
        val targetZ = bandit.z + 1.2f
        val navigation = CreepNavigation()
        var x = bandit.x
        var z = bandit.z
        repeat(12) {
            val (nextX, nextZ) = navigation.step(x, z, bandit.x, targetZ, 0.1f)
            x = nextX
            z = nextZ
        }
        assertTrue(z > bandit.z + 0.8f, "Bandit stayed stuck at $x,$z")
        assertEquals(bandit.x, x, 0.05f)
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

    @Test
    fun `grounded tells terrain, obstacle tops and air apart`() {
        assertTrue(WorldCollision.grounded(0f, 0f, 0f))
        assertTrue(WorldCollision.grounded(3f, 1.5f, -3f))
        assertTrue(WorldCollision.grounded(3f, 1.6f, 3f))
        assertFalse(WorldCollision.grounded(0f, 0.6f, 0f))
        assertFalse(WorldCollision.grounded(3f, 1.2f, -3f))
        // За краем платформы опоры уже нет, хотя высота прежняя.
        assertFalse(WorldCollision.grounded(3f, 1.6f, 3.7f))
    }

    @Test
    fun `thin town wall cannot be crossed by a fast pose`() {
        val y = Terrain.walkingHeight(-13.7f, 44f)
        val wall = WorldCollision.buildingWalls.first { it.name == "Лавка" && it.minX < -13f && it.maxX > -13f }
        val (x, _, z) = WorldCollision.resolvePose(-13.7f, y, 44f, -12f, y, 44f, 0.25f)
        assertTrue(x < -13f, "Tunneled through the shop wall to x=$x")
        assertTrue(x > -13.7f, "Pose should advance up to the wall, x=$x")
        assertTrue(x + WorldCollision.BODY_WIDTH / 2f <= wall.maxX + 0.001f || x + WorldCollision.BODY_WIDTH / 2f <= wall.minX + 0.001f,
            "Body overlaps the wall")
        assertFalse(WorldCollision.blocked(x, y, z))
    }

    @Test
    fun `a walking pose climbs a natural slope and stays on the ground`() {
        var slope: Triple<Float, Float, Float>? = null
        val step = WorldCollision.WALK_SPEED * 0.25f
        loop@ for (x in -30 until 30) for (z in -30 until 30) {
            val x0 = x.toFloat()
            val z0 = z.toFloat()
            val h0 = Terrain.walkingHeight(x0, z0)
            val h1 = Terrain.walkingHeight(x0 + step, z0)
            if (h1 - h0 > 0.03f && h1 - h0 < 0.25f &&
                !WorldCollision.blocked(x0, h0, z0) && !WorldCollision.blocked(x0 + step, h1, z0)
            ) {
                slope = Triple(x0, z0, h0)
                break@loop
            }
        }
        val (x0, z0, h0) = slope ?: error("No free walkable slope found")
        val h1 = Terrain.walkingHeight(x0 + step, z0)
        val (x, y, z) = WorldCollision.resolvePose(
            x0, h0, z0, x0 + step, h1, z0, 0.25f,
        )
        assertEquals(x0 + step, x, 0.01f)
        assertEquals(h1, y, 0.005f)
        assertEquals(z0, z, 0.001f)
        assertTrue(WorldCollision.grounded(x, y, z))
        assertFalse(WorldCollision.blocked(x, y, z))
    }
}
