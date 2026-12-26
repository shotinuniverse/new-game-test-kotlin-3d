package game.client

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GlbAnimationLoaderTest {
    private fun fixture(interpolation: String = "LINEAR"): ByteArray {
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":32}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":8},{"buffer":0,"byteOffset":8,"byteLength":24}],"accessors":[{"bufferView":0,"componentType":5126,"count":2,"type":"SCALAR"},{"bufferView":1,"componentType":5126,"count":2,"type":"VEC3"}],"nodes":[{}],"animations":[{"name":"move","samplers":[{"input":0,"output":1,"interpolation":"$interpolation"}],"channels":[{"sampler":0,"target":{"node":0,"path":"translation"}}]}]}"""
        val text = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + text.size + 8 + 32).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(text.size).putInt(0x4e4f534a).put(text)
        file.putInt(32).putInt(0x004e4942)
        floatArrayOf(0f, 2f, 0f, 0f, 0f, 4f, 2f, 0f).forEach(file::putFloat)
        return file.array()
    }

    @Test fun loadsAndSamplesNodeAnimation() {
        val animation = GlbAnimationLoader.read(fixture()).single()
        assertEquals("move", animation.name)
        assertEquals(0, animation.channels.single().node)
        assertContentEquals(floatArrayOf(2f, 1f, 0f), animation.channels.single().sample(1f))
        assertContentEquals(floatArrayOf(0f, 0f, 0f), GlbAnimationLoader.read(fixture("STEP")).single().channels.single().sample(1f))
    }

    @Test fun rejectsInvalidSplineDataAndTruncation() {
        assertFailsWith<IllegalArgumentException> { GlbAnimationLoader.read(fixture("CUBICSPLINE")) }
        assertFailsWith<IllegalArgumentException> { GlbAnimationLoader.read(fixture().dropLast(1).toByteArray()) }
    }
}
