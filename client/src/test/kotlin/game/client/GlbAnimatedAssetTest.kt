package game.client

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals

class GlbAnimatedAssetTest {
    private fun fixture(): ByteArray {
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":92}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":12},{"buffer":0,"byteOffset":48,"byteLength":12},{"buffer":0,"byteOffset":60,"byteLength":8},{"buffer":0,"byteOffset":68,"byteLength":24}],"accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":5121,"count":3,"type":"VEC4"},{"bufferView":2,"componentType":5121,"normalized":true,"count":3,"type":"VEC4"},{"bufferView":3,"componentType":5126,"count":2,"type":"SCALAR"},{"bufferView":4,"componentType":5126,"count":2,"type":"VEC3"}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2}}]}],"nodes":[{"mesh":0,"skin":0},{ }],"skins":[{"joints":[1]}],"animations":[{"samplers":[{"input":3,"output":4}],"channels":[{"sampler":0,"target":{"node":1,"path":"translation"}}]}]}"""
        val text = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + text.size + 8 + 92).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(text.size).putInt(0x4e4f534a).put(text)
        file.putInt(92).putInt(0x004e4942)
        floatArrayOf(0f,0f,0f, 1f,0f,0f, 0f,1f,0f).forEach(file::putFloat)
        file.put(ByteArray(12))
        repeat(3) { file.put(byteArrayOf(-1,0,0,0)) }
        floatArrayOf(0f,1f, 0f,0f,0f, 2f,0f,0f).forEach(file::putFloat)
        return file.array()
    }

    @Test fun loadsAndPosesSkinnedPrimitiveFromOneFile() {
        val asset = GlbAnimatedAsset.read(fixture())
        val part = asset.parts.single()
        assertEquals(0, part.node)
        val world = GlbPose.evaluate(asset.nodes, asset.animations.single(), 0.5f)
        val matrices = part.skeleton.jointMatrices(world[part.node], world)
        val posed = GlbSkinning.positions(part.mesh.positions, part.influences.joints, part.influences.weights, matrices)
        assertContentEquals(floatArrayOf(1f,0f,0f, 2f,0f,0f, 1f,1f,0f), posed)
    }
}
