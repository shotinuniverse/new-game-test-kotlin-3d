package game.client

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*

class GlbLoaderTest {
    private fun normalFixture(scale: String): ByteArray {
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":72}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":36}],"accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":5126,"count":3,"type":"VEC3"}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":1}}]}],"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"scale":$scale,"mesh":0}]}"""
        val jsonBytes = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + jsonBytes.size + 8 + 72).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(jsonBytes.size).putInt(0x4e4f534a).put(jsonBytes)
        file.putInt(72).putInt(0x004e4942)
        floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach(file::putFloat)
        repeat(3) { file.putFloat(1f).putFloat(1f).putFloat(0f) }
        return file.array()
    }
    private fun texturedFixture(png: ByteArray, integerUv: Boolean = false): ByteArray {
        val uvSize = if (integerUv) 6 else 24
        val imageOffset = 36 + uvSize
        val length = imageOffset + png.size
        val padded = (length + 3) and -4
        val componentType = if (integerUv) 5121 else 5126
        val normalized = if (integerUv) ",\"normalized\":true" else ""
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":$length}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":$uvSize},{"buffer":0,"byteOffset":$imageOffset,"byteLength":${png.size}}],"accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":$componentType,"count":3,"type":"VEC2"$normalized}],"images":[{"bufferView":2,"mimeType":"image/png"}],"samplers":[{"magFilter":9728,"minFilter":9728,"wrapS":33071,"wrapT":33071}],"textures":[{"source":0,"sampler":0}],"materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0}}}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1},"material":0}]}]}"""
        val jsonBytes = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + jsonBytes.size + 8 + padded).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(jsonBytes.size).putInt(0x4e4f534a).put(jsonBytes)
        file.putInt(padded).putInt(0x004e4942)
        floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach(file::putFloat)
        if (integerUv) file.put(byteArrayOf(0, 0, -1, 0, 0, -1))
        else floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f).forEach(file::putFloat)
        file.put(png)
        return file.array()
    }
    private fun fixture(scene: Boolean = false, material: Boolean = false, instances: Boolean = false, mirrored: Boolean = false, bufferLength: Int = 42): ByteArray {
        val sceneJson = if (mirrored) """, "scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"scale":[-1,1,1],"mesh":0}]""" else if (instances) """, "scene":0,"scenes":[{"nodes":[0,1]}],"nodes":[{"mesh":0},{"translation":[2,0,0],"mesh":0}]""" else if (scene) """, "scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"translation":[2,3,4],"children":[1]},{"scale":[2,2,2],"mesh":0}]""" else ""
        val materialJson = if (material) """, "materials":[{"pbrMetallicRoughness":{"baseColorFactor":[0.5,0.25,0.75,1],"metallicFactor":0.2,"roughnessFactor":0.8}}]""" else ""
        val materialRef = if (material) ",\"material\":0" else ""
        val json = """{"asset":{"version":"2.0"},"buffers":[{"byteLength":$bufferLength}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":6}],"accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":5123,"count":3,"type":"SCALAR"}],"meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1$materialRef}]}]$sceneJson$materialJson}"""
        val jsonBytes = json.padEnd((json.length + 3) and -4, ' ').toByteArray()
        val file = ByteBuffer.allocate(12 + 8 + jsonBytes.size + 8 + 44).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0x46546c67).putInt(2).putInt(file.capacity())
        file.putInt(jsonBytes.size).putInt(0x4e4f534a).put(jsonBytes)
        file.putInt(44).putInt(0x004e4942)
        floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach(file::putFloat)
        file.putShort(0).putShort(1).putShort(2).putShort(0)
        return file.array()
    }

    @Test fun readsIndexedTriangle() {
        val mesh = GlbLoader.read(fixture())
        assertContentEquals(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f), mesh.positions)
        assertContentEquals(intArrayOf(0, 1, 2), mesh.indices)
    }

    @Test fun rejectsTruncatedFile() {
        assertFailsWith<IllegalArgumentException> { GlbLoader.read(fixture().dropLast(1).toByteArray()) }
    }

    @Test fun rejectsBufferViewsOutsideDeclaredLength() {
        assertFailsWith<IllegalArgumentException> { GlbLoader.read(fixture(bufferLength = 41)) }
        assertFailsWith<IllegalArgumentException> { GlbLoader.read(fixture(bufferLength = 45)) }
    }

    @Test fun appliesParentAndChildTransforms() {
        assertContentEquals(floatArrayOf(2f, 3f, 4f, 4f, 3f, 4f, 2f, 5f, 4f), GlbLoader.read(fixture(true)).positions)
    }

    @Test fun nodeLoaderReconstructsHierarchyFromGlb() {
        val nodes = GlbNodeLoader.read(fixture(scene = true))
        assertEquals(2, nodes.size)
        assertContentEquals(intArrayOf(1), nodes[0].children)
        val world = GlbPose.evaluate(nodes, null, 0f)
        val position = world[1].transformPosition(org.joml.Vector3f(1f, 0f, 0f))
        assertEquals(4f, position.x, 0.00001f)
        assertEquals(3f, position.y, 0.00001f)
        assertEquals(4f, position.z, 0.00001f)
    }

    @Test fun readsPbrMaterialFactors() {
        val material = requireNotNull(GlbLoader.read(fixture(material = true)).material)
        assertContentEquals(floatArrayOf(0.5f, 0.25f, 0.75f, 1f), material.baseColor)
        assertEquals(0.2f, material.metallic)
        assertEquals(0.8f, material.roughness)
    }

    @Test fun loadsMultipleInstances() {
        val meshes = GlbLoader.readScene(fixture(instances = true))
        assertEquals(2, meshes.size)
        assertEquals(0f, meshes[0].positions[0])
        assertEquals(2f, meshes[1].positions[0])
        assertFailsWith<IllegalArgumentException> { GlbLoader.read(fixture(instances = true)) }
    }

    @Test fun mirroredNodesPreserveFrontFace() {
        val mesh = GlbLoader.read(fixture(mirrored = true))
        assertContentEquals(intArrayOf(0, 2, 1), mesh.indices)
        assertContentEquals(floatArrayOf(0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f, 0f), mesh.positions)
    }

    @Test fun transformsNormalsWithInverseTranspose() {
        val normals = requireNotNull(GlbLoader.read(normalFixture("[2,1,1]")).normals)
        assertEquals(1f / kotlin.math.sqrt(5f), normals[0], 0.00001f)
        assertEquals(2f / kotlin.math.sqrt(5f), normals[1], 0.00001f)
        assertFailsWith<IllegalArgumentException> { GlbLoader.read(normalFixture("[0,1,1]")) }
    }

    @Test fun drawsIndexedGlbTriangleOnGpu() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(64, 64, "GLB test", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0, 0, 64, 64)
            glClearColor(0f, 0f, 0f, 1f)
            glClear(GL_COLOR_BUFFER_BIT)
            glColor3f(1f, 0f, 0f)
            val previousColors = ByteBuffer.allocateDirect(3 * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            repeat(3) { previousColors.put(0f).put(1f).put(0f) }
            previousColors.flip()
            glColorPointer(3, GL_FLOAT, 0, previousColors)
            glEnableClientState(GL_COLOR_ARRAY)
            GlbMeshBuffer(GlbLoader.read(fixture())).use { it.draw() }
            assertEquals(GL_NO_ERROR, glGetError())
            assertEquals(true, glIsEnabled(GL_COLOR_ARRAY))
            val pixel = ByteBuffer.allocateDirect(4)
            glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
            assertEquals(255, pixel.get(0).toInt() and 255)
            assertEquals(255, pixel.get(1).toInt() and 255)
            assertEquals(255, pixel.get(2).toInt() and 255)
            glClear(GL_COLOR_BUFFER_BIT)
            val masked = GlbLoader.read(fixture()).copy(material = GlbLoader.Material(
                floatArrayOf(1f, 1f, 1f, 0.25f), 0f, 1f, alphaMode = "MASK", alphaCutoff = 0.5f,
            ))
            GlbMeshBuffer(masked).use { it.draw() }
            glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
            assertEquals(0, pixel.get(0).toInt() and 255)
            glClear(GL_COLOR_BUFFER_BIT)
            val backFace = GlbLoader.read(fixture()).copy(indices = intArrayOf(0, 2, 1), material = GlbLoader.Material(
                floatArrayOf(1f, 1f, 1f, 1f), 0f, 1f, doubleSided = true,
            ))
            GlbMeshBuffer(backFace).use { it.draw() }
            glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
            assertEquals(255, pixel.get(0).toInt() and 255)
        } finally {
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test fun drawsEmbeddedBaseColorTexture() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(64, 64, "GLB texture test", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            val image = java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, 0xffff0000.toInt())
            val output = java.io.ByteArrayOutputStream()
            check(javax.imageio.ImageIO.write(image, "png", output))
            val mesh = GlbLoader.read(texturedFixture(output.toByteArray()))
            assertContentEquals(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), GlbLoader.read(texturedFixture(output.toByteArray(), true)).texCoords)
            assertContentEquals(output.toByteArray(), requireNotNull(mesh.material?.baseColorImage))
            assertEquals(9728, mesh.material?.sampler?.minFilter)
            assertContentEquals(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), mesh.texCoords)
            glViewport(0, 0, 64, 64)
            glClearColor(0f, 0f, 0f, 1f)
            glClear(GL_COLOR_BUFFER_BIT)
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 4)
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 1)
            GlbMeshBuffer(mesh).use { it.draw() }
            assertEquals(GL_NO_ERROR, glGetError())
            assertEquals(4, glGetInteger(GL_UNPACK_ROW_LENGTH))
            assertEquals(1, glGetInteger(GL_UNPACK_SKIP_PIXELS))
            val pixel = ByteBuffer.allocateDirect(4)
            glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
            assertEquals(255, pixel.get(0).toInt() and 255)
            assertEquals(0, pixel.get(1).toInt() and 255)
            // A tangent-space normal pointing away from the sun changes the same texel.
            val eye = org.joml.Vector3f(0f,0f,1f)
            glTranslatef(0f,0f,-1f)
            val sky = defaultSkyState().copy(sunX=.8f,sunY=.4f,sunZ=.45f,daylight=1f)
            Materials.frame(eye,sky,defaultWeatherState().copy(sunVisibility=1f))
            fun red(normal:Int):Int {
                image.setRGB(0,0,normal)
                output.reset()
                check(javax.imageio.ImageIO.write(image,"png",output))
                val mat = requireNotNull(mesh.material)
                val map = GlbLoader.ImageMap(output.toByteArray(),mat.sampler)
                glClear(GL_COLOR_BUFFER_BIT)
                GlbMeshBuffer(mesh.copy(material=mat.copy(metallic=0f,maps=mapOf("normal" to map)))).use { it.draw() }
                glReadPixels(40,40,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel)
                assertEquals(GL_NO_ERROR,glGetError())
                return pixel.get(0).toInt() and 255
            }
            kotlin.test.assertTrue(red(0xff8080ff.toInt()) > red(0xff008080.toInt()) + 10)
        } finally {
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test fun resourceManagerLoadsDrawsDisposesAndReloads() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(64, 64, "GLB resource test", 0, 0)
        check(window != 0L)
        val testRoot = java.io.File(GlbLoaderTest::class.java.protectionDomain.codeSource.location.toURI())
        val resource = java.io.File(testRoot, "glb-resource-test.glb")
        try {
            resource.writeBytes(fixture())
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0, 0, 64, 64)
            repeat(2) {
                glClearColor(0f, 0f, 0f, 1f)
                glClear(GL_COLOR_BUFFER_BIT)
                GlbModels.draw("/glb-resource-test.glb")
                GlbModels.draw("/glb-resource-test.glb")
                assertEquals(GL_NO_ERROR, glGetError())
                val pixel = ByteBuffer.allocateDirect(4)
                glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                assertEquals(255, pixel.get(0).toInt() and 255)
                GlbModels.dispose()
            }
        } finally {
            GlbModels.dispose()
            resource.delete()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test fun updatesVertexBufferForAnimation() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(64, 64, "GLB animation buffer test", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0, 0, 64, 64)
            val mesh = GlbLoader.read(fixture())
            GlbMeshBuffer(mesh).use { buffer ->
                buffer.updateGeometry(floatArrayOf(-1f, -1f, 0f, 0f, -1f, 0f, -1f, 0f, 0f))
                glClearColor(0f, 0f, 0f, 1f)
                glClear(GL_COLOR_BUFFER_BIT)
                buffer.draw()
                val pixel = ByteBuffer.allocateDirect(4)
                glReadPixels(8, 8, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                assertEquals(255, pixel.get(0).toInt() and 255)
                glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                assertEquals(0, pixel.get(0).toInt() and 255)
                assertEquals(GL_NO_ERROR, glGetError())
            }
        } finally {
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
