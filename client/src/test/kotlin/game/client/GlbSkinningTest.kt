package game.client

import org.joml.Matrix4f
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class GlbSkinningTest {
    @Test fun transformsNormalsWithInverseTranspose() {
        val normals = GlbSkinning.normals(floatArrayOf(1f, 1f, 0f), intArrayOf(0, 0, 0, 0),
            floatArrayOf(1f, 0f, 0f, 0f), listOf(Matrix4f().scaling(2f, 1f, 1f)))
        kotlin.test.assertEquals(1f / kotlin.math.sqrt(5f), normals[0], 0.00001f)
        kotlin.test.assertEquals(2f / kotlin.math.sqrt(5f), normals[1], 0.00001f)
        assertFailsWith<IllegalArgumentException> {
            GlbSkinning.normals(floatArrayOf(1f, 0f, 0f), intArrayOf(0, 0, 0, 0),
                floatArrayOf(1f, 0f, 0f, 0f), listOf(Matrix4f().scaling(0f, 1f, 1f)))
        }
    }

    @Test fun blendsJointTransformsAndNormalizesWeights() {
        val positions = floatArrayOf(1f, 0f, 0f)
        val joints = intArrayOf(0, 1, 0, 0)
        val weights = floatArrayOf(1f, 3f, 0f, 0f)
        val matrices = listOf(Matrix4f(), Matrix4f().translation(0f, 4f, 0f))
        assertContentEquals(floatArrayOf(1f, 3f, 0f), GlbSkinning.positions(positions, joints, weights, matrices))
        assertFailsWith<IllegalArgumentException> { GlbSkinning.positions(positions, joints, FloatArray(4), matrices) }
        assertFailsWith<IllegalArgumentException> { GlbSkinning.positions(positions, intArrayOf(2, 0, 0, 0), weights, matrices) }
    }
}
