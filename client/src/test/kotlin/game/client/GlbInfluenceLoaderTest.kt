package game.client

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class GlbInfluenceLoaderTest {
    private fun fixture(weight: Byte = -1): ByteArray {
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":8}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":4},{"buffer":0,"byteOffset":4,"byteLength":4}],"accessors":[{"count":1,"type":"VEC3","componentType":5126},{"bufferView":0,"count":1,"type":"VEC4","componentType":5121},{"bufferView":1,"count":1,"type":"VEC4","componentType":5121,"normalized":true}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2}}]}]}"""
        val text = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + text.size + 8 + 8).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(text.size).putInt(0x4e4f534a).put(text)
        file.putInt(8).putInt(0x004e4942)
        file.put(byteArrayOf(2, 1, 0, 0, weight, 0, 0, 0))
        return file.array()
    }

    @Test fun readsJointIndicesAndNormalizedWeights() {
        val influences = GlbInfluenceLoader.read(fixture(), 0, 0)
        assertContentEquals(intArrayOf(2, 1, 0, 0), influences.joints)
        assertContentEquals(floatArrayOf(1f, 0f, 0f, 0f), influences.weights)
        assertFailsWith<IllegalArgumentException> { GlbInfluenceLoader.read(fixture(0), 0, 0) }
    }
}
