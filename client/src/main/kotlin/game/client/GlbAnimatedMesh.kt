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
    private var cpuGeometry = false

    init {
        require(meshNode in nodes.indices)
        require(joints.size == mesh.positions.size / 3 * 4 && weights.size == joints.size)
        buffer = GlbMeshBuffer(mesh)
        if (skeleton.joints.size <= 48) buffer.configureSkin(joints,weights)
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

    fun drawPose(world: List<Matrix4f>, armFlush: Float = 0f,
                 matrixCache: MutableMap<Pair<Int, GlbSkeleton>, List<Matrix4f>>? = null) {
        fun matrices(): List<Matrix4f> = matrixCache?.getOrPut(meshNode to skeleton) {
            skeleton.jointMatrices(world[meshNode],world)
        } ?: skeleton.jointMatrices(world[meshNode],world)
        if (Materials.available && Materials.gpuSkinning && skeleton.joints.size <= 48) {
            if (cpuGeometry) {
                buffer.updateGeometry(mesh.positions,mesh.normals)
                cpuGeometry = false
            }
            val matrices = matrices()
            glPushMatrix()
            try {
                glMultMatrixf(world[meshNode].get(FloatArray(16)))
                buffer.drawTinted(if (armFlush > 0f) armWeights else null, armFlush, matrices)
            } finally { glPopMatrix() }
            return
        }
        val transform = updatePose(world,matrices())
        glPushMatrix()
        try {
            glMultMatrixf(transform.get(FloatArray(16)))
            if (armFlush > 0f) buffer.drawTinted(armWeights, armFlush) else draw()
        } finally {
            glPopMatrix()
        }
    }

    private fun updatePose(world: List<Matrix4f>, matrices: List<Matrix4f> = skeleton.jointMatrices(world[meshNode],world)): Matrix4f {
        val positions = GlbSkinning.positions(mesh.positions, joints, weights, matrices, skinnedPositions)
        val normals = mesh.normals?.let { GlbSkinning.normals(it, joints, weights, matrices, skinnedNormals) }
        buffer.updateGeometry(positions, normals)
        cpuGeometry = true
        return Matrix4f(world[meshNode])
    }

    fun draw() = buffer.draw()

    override fun close() = buffer.close()
}
