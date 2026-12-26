package game.client

import org.joml.Matrix4f
import org.joml.Matrix3f
import org.joml.Vector3f

/** CPU skinning for four joint influences per vertex in mesh-local coordinates. */
internal object GlbSkinning {
    fun normals(normals: FloatArray, joints: IntArray, weights: FloatArray, matrices: List<Matrix4f>,
        output: FloatArray = FloatArray(normals.size)): FloatArray {
        require(output.size == normals.size)
        require(normals.size % 3 == 0)
        val vertices = normals.size / 3
        require(joints.size == vertices * 4 && weights.size == vertices * 4)
        require(normals.all(Float::isFinite) && weights.all { it.isFinite() && it >= 0f })
        val normalMatrices = matrices.map {
            Matrix3f(it).also { matrix ->
                require(kotlin.math.abs(matrix.determinant()) > 1e-12f) { "Singular joint matrix" }
                matrix.invert().transpose()
            }
        }
        val source = Vector3f()
        val temp = Vector3f()
        val sum = Vector3f()
        for (vertex in 0 until vertices) {
            val normal = source.set(normals[vertex * 3], normals[vertex * 3 + 1], normals[vertex * 3 + 2])
            sum.zero()
            for (influence in 0..3) {
                val index = vertex * 4 + influence
                val weight = weights[index]
                if (weight == 0f) continue
                require(joints[index] in normalMatrices.indices) { "Joint index is out of bounds" }
                sum.fma(weight, normalMatrices[joints[index]].transform(normal,temp))
            }
            require(sum.isFinite && sum.lengthSquared() > 1e-12f) { "Invalid skinned normal" }
            sum.normalize()
            output[vertex * 3] = sum.x
            output[vertex * 3 + 1] = sum.y
            output[vertex * 3 + 2] = sum.z
        }
        return output
    }

    fun positions(positions: FloatArray, joints: IntArray, weights: FloatArray, matrices: List<Matrix4f>,
        output: FloatArray = FloatArray(positions.size)): FloatArray {
        require(output.size == positions.size)
        require(positions.size % 3 == 0)
        val vertices = positions.size / 3
        require(joints.size == vertices * 4 && weights.size == vertices * 4)
        require(positions.all(Float::isFinite) && weights.all { it.isFinite() && it >= 0f })
        val source = Vector3f()
        val temp = Vector3f()
        val sum = Vector3f()
        for (vertex in 0 until vertices) {
            val position = source.set(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2])
            sum.zero()
            var weightSum = 0f
            for (influence in 0..3) {
                val index = vertex * 4 + influence
                val weight = weights[index]
                if (weight == 0f) continue
                require(joints[index] in matrices.indices) { "Joint index is out of bounds" }
                val transformed = matrices[joints[index]].transformPosition(position,temp)
                require(transformed.isFinite)
                sum.fma(weight, transformed)
                weightSum += weight
            }
            require(weightSum > 0f && weightSum.isFinite()) { "Vertex has no joint weight" }
            sum.div(weightSum)
            output[vertex * 3] = sum.x
            output[vertex * 3 + 1] = sum.y
            output[vertex * 3 + 2] = sum.z
        }
        return output
    }
}
