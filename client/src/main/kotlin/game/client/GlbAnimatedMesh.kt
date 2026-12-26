package game.client

import org.joml.Matrix4f
import org.lwjgl.opengl.GL11.*

/** A single skinned mesh instance; create, update, draw and close on the GL thread. */
internal class GlbAnimatedMesh(
    private val mesh: GlbLoader.Mesh,
    private val meshNode: Int,
    private val nodes: List<GlbPose.Node>,
    private val skeleton: GlbSkeleton,
    private val joints: IntArray,
    private val weights: FloatArray,
) : AutoCloseable {
    private val skinnedPositions = FloatArray(mesh.positions.size)
    private val skinnedNormals = FloatArray(mesh.normals?.size ?: 0)
    private val buffer: GlbMeshBuffer

    init {
        require(meshNode in nodes.indices)
        require(joints.size == mesh.positions.size / 3 * 4 && weights.size == joints.size)
        buffer = GlbMeshBuffer(mesh)
    }

    fun update(animation: GlbAnimationLoader.Animation?, time: Float): Matrix4f {
        return updatePose(GlbPose.evaluate(nodes, animation, time))
    }

    private val armWeights by lazy {
        val arm = skeleton.joints.map { nodes[it].name in setOf("rightArm","elbow","wrist") }
        FloatArray(joints.size / 4) { v ->
            var weight = 0f
            for (i in v*4 until v*4+4) if (arm[joints[i]]) weight += weights[i]
            weight
        }
    }

    fun drawPose(world: List<Matrix4f>, armFlush: Float = 0f) {
        val transform = updatePose(world)
        glPushMatrix()
        try {
            glMultMatrixf(transform.get(FloatArray(16)))
            if (armFlush > 0f) buffer.drawTinted(armWeights, armFlush) else draw()
        } finally {
            glPopMatrix()
        }
    }

    private fun updatePose(world: List<Matrix4f>): Matrix4f {
        val matrices = skeleton.jointMatrices(world[meshNode], world)
        val positions = GlbSkinning.positions(mesh.positions, joints, weights, matrices, skinnedPositions)
        val normals = mesh.normals?.let { GlbSkinning.normals(it, joints, weights, matrices, skinnedNormals) }
        buffer.updateGeometry(positions, normals)
        return Matrix4f(world[meshNode])
    }

    fun draw() = buffer.draw()

    override fun close() = buffer.close()
}
