package game.client

import org.joml.Matrix4f

/** A glTF skin refers to scene nodes and their inverse bind transforms. */
internal class GlbSkeleton(val joints: IntArray, val inverseBind: List<Matrix4f>) {
    init {
        require(joints.isNotEmpty() && joints.size == inverseBind.size)
        require(joints.all { it >= 0 } && joints.toSet().size == joints.size)
        require(inverseBind.all { it.isFinite })
    }

    /** The resulting matrices transform mesh-local bind positions into mesh-local posed positions. */
    fun jointMatrices(meshWorld: Matrix4f, nodeWorld: List<Matrix4f>): List<Matrix4f> {
        require(meshWorld.isFinite && kotlin.math.abs(meshWorld.determinant()) > 1e-12f)
        val inverseMesh = Matrix4f(meshWorld).invert()
        return joints.mapIndexed { index, joint ->
            require(joint in nodeWorld.indices && nodeWorld[joint].isFinite)
            Matrix4f(inverseMesh).mul(nodeWorld[joint]).mul(inverseBind[index])
        }
    }
}
