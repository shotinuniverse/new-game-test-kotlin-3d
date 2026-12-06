package game.shared

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorldCollisionTest {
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

    @Test
    fun `a pose from the top of the platform steps off instead of sticking`() {
        val (x, y, z) = WorldCollision.resolvePose(3f, 1.6f, 3f, 0f, 0f, 8f, 0.25f)
        val moved = sqrt((x - 3f) * (x - 3f) + (z - 3f) * (z - 3f))
        assertTrue(moved > 1f, "stuck on the platform at $x $y $z")
        assertTrue(y < 1.6f, "did not start down, y=$y")
        assertFalse(WorldCollision.blocked(x, y, z))
    }
}
