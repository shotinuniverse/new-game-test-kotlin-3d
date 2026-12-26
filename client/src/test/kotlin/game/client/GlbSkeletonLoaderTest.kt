package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GlbSkeletonLoaderTest {
    private fun fixture(): ByteArray {
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":64}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":64}],"accessors":[{"bufferView":0,"componentType":5126,"count":1,"type":"MAT4"}],"nodes":[{},{}],"skins":[{"joints":[1],"inverseBindMatrices":0}]}"""
        val text = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + text.size + 8 + 64).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(text.size).putInt(0x4e4f534a).put(text)
        file.putInt(64).putInt(0x004e4942)
        Matrix4f().translation(-1f, 0f, 0f).get(FloatArray(16)).forEach(file::putFloat)
        return file.array()
    }

    @Test fun readsBindMatrixAndBuildsJointTransform() {
        val skin = GlbSkeletonLoader.read(fixture()).single()
        val transforms = skin.jointMatrices(Matrix4f().translation(2f, 0f, 0f),
            listOf(Matrix4f(), Matrix4f().translation(5f, 0f, 0f)))
        val result = transforms.single().transformPosition(Vector3f())
        assertEquals(2f, result.x, 0.00001f)
        assertFailsWith<IllegalArgumentException> { skin.jointMatrices(Matrix4f().scaling(0f), listOf(Matrix4f(), Matrix4f())) }
    }

    @Test fun rejectsTruncatedFile() {
        assertFailsWith<IllegalArgumentException> { GlbSkeletonLoader.read(fixture().dropLast(1).toByteArray()) }
    }
}
