package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GlbPoseTest {
    @Test fun animationMovesJointThroughParentHierarchy() {
        val nodes = listOf(GlbPose.Node(children = intArrayOf(1), translation = Vector3f(2f, 0f, 0f)), GlbPose.Node())
        val channel = GlbAnimationLoader.Channel(1, "translation", floatArrayOf(0f, 1f),
            floatArrayOf(0f, 0f, 0f, 0f, 2f, 0f), GlbAnimation.Interpolation.LINEAR)
        val worlds = GlbPose.evaluate(nodes, GlbAnimationLoader.Animation(null, listOf(channel)), 0.5f)
        val skin = GlbSkeleton(intArrayOf(1), listOf(Matrix4f()))
        val point = skin.jointMatrices(Matrix4f(), worlds).single().transformPosition(Vector3f())
        assertEquals(2f, point.x, 0.00001f)
        assertEquals(1f, point.y, 0.00001f)
    }

    @Test fun rejectsCyclicHierarchy() {
        val nodes = listOf(GlbPose.Node(children = intArrayOf(1)), GlbPose.Node(children = intArrayOf(0)))
        assertFailsWith<IllegalArgumentException> { GlbPose.evaluate(nodes, null, 0f) }
    }
}
