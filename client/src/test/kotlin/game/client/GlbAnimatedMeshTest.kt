package game.client

import org.joml.Matrix4f
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals

class GlbAnimatedMeshTest {
    @Test fun blenderLanternSwingsAndBlendsOverBackground() {
        val path = "/meshes/stable-lamp.glb"
        val asset = GlbAnimatedAsset.read(requireNotNull(javaClass.getResourceAsStream(path)).use { it.readBytes() })
        val metal = asset.parts.first { it.mesh.material?.baseColorImage != null }.mesh
        val material = requireNotNull(metal.material)
        assertEquals(GL_LINEAR_MIPMAP_LINEAR, material.sampler.minFilter)
        kotlin.test.assertTrue(metal.texCoords!!.distinct().size > 2)
        kotlin.test.assertTrue(material.maps.getValue("metallicRoughness").bytes.isNotEmpty())
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(256, 256, "Blender GLB", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0, 0, 256, 256)
            glMatrixMode(GL_PROJECTION)
            glOrtho(-0.32, 0.32, -0.6, 0.04, -1.0, 1.0)
            glMatrixMode(GL_MODELVIEW)
            glEnable(GL_DEPTH_TEST)
            fun frame(t: Float, blue: Float): ByteBuffer {
                glClearColor(0f, 0f, blue, 1f)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                GlbModels.drawAnimated(path, t)
                val data = ByteBuffer.allocateDirect(256 * 256 * 4)
                glReadPixels(0, 0, 256, 256, GL_RGBA, GL_UNSIGNED_BYTE, data)
                assertEquals(GL_NO_ERROR, glGetError())
                return data
            }
            val a = frame(1f, 0f)
            val b = frame(3f, 0f)
            val c = frame(1f, 1f)
            kotlin.test.assertTrue((0 until 65536).count { a.getInt(it*4) != b.getInt(it*4) } > 500)
            kotlin.test.assertTrue((0 until 65536).count {
                val i = it*4+2
                (c.get(i).toInt() and 255) - (a.get(i).toInt() and 255) in 1..254
            } > 500)
        } finally {
            GlbModels.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test fun animationUpdatesSkinnedGeometryOnGpu() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(64, 64, "GLB skinning test", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0, 0, 64, 64)
            val mesh = GlbLoader.Mesh(floatArrayOf(-1f,-1f,0f, 0f,-1f,0f, -1f,0f,0f), intArrayOf(0,1,2))
            val nodes = listOf(GlbPose.Node(), GlbPose.Node())
            val skeleton = GlbSkeleton(intArrayOf(1), listOf(Matrix4f()))
            val joints = IntArray(12)
            val weights = floatArrayOf(1f,0f,0f,0f, 1f,0f,0f,0f, 1f,0f,0f,0f)
            val animation = GlbAnimationLoader.Animation(null, listOf(GlbAnimationLoader.Channel(1, "translation",
                floatArrayOf(0f, 1f), floatArrayOf(0f,0f,0f, 1f,1f,0f), GlbAnimation.Interpolation.LINEAR)))
            GlbAnimatedMesh(mesh, 0, nodes, skeleton, joints, weights).use { animated ->
                animated.update(animation, 1f)
                glClearColor(0f, 0f, 0f, 1f)
                glClear(GL_COLOR_BUFFER_BIT)
                animated.draw()
                val pixel = ByteBuffer.allocateDirect(4)
                glReadPixels(40, 40, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                assertEquals(255, pixel.get(0).toInt() and 255)
                glReadPixels(8, 8, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                assertEquals(0, pixel.get(0).toInt() and 255)
                assertEquals(GL_NO_ERROR, glGetError())
            }
        } finally {
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
