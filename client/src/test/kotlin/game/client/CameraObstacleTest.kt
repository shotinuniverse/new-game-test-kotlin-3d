package game.client

import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.test.Test
import kotlin.test.assertTrue

class CameraObstacleTest {
    @Test fun cameraPullsInQuicklyButDoesNotFlickerBackOut() {
        val tree = WorldCollision.trees.first { it.height > 3f }
        val camera = FollowCamera()
        val behindTrunk = Vector3f(tree.x, 1.2f, tree.z - 1.5f)
        val blocked = camera.eye(behindTrunk, 0f, 1f / 60f).distance(behindTrunk)
        assertTrue(blocked < 2.5f, "tree trunk should pull the camera in, got $blocked")
        val openTarget = Vector3f(0f, 12f, 0f)
        val firstClear = camera.eye(openTarget, 0f, 1f / 60f).distance(openTarget)
        assertTrue(firstClear < blocked + 0.05f, "camera must not snap out on the first clear frame")
        repeat(120) { camera.eye(openTarget, 0f, 1f / 60f) }
        val settled = camera.eye(openTarget, 0f, 1f / 60f).distance(openTarget)
        assertTrue(settled > 4.0f, "after a clear spell the camera should ease back out, got $settled")
    }
}
