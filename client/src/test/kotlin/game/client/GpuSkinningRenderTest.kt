package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals

class GpuSkinningRenderTest {
    @Test fun horseMatchesCpuSkinning() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val window=glfwCreateWindow(256,256,"horse skinning comparison",0,0)
        check(window!=0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0,0,256,256)
            glEnable(GL_DEPTH_TEST)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(Matrix4f().ortho(-2f,2f,-.3f,2.8f,.1f,10f).get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glLoadMatrixf(Matrix4f().lookAt(3f,1.5f,-4f,0f,1f,0f,0f,1f,0f).get(FloatArray(16)))
            Materials.frame(Vector3f(3f,1.5f,-4f),defaultSkyState(),defaultWeatherState())
            assumeTrue(Materials.gpuSkinning)
            fun render(gpu: Boolean, phase: Float): ByteArray {
                Materials.gpuSkinning=gpu
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                HorseModel.draw(0x814D2A,phase,.22f,false,false,1L)
                val pixels=ByteBuffer.allocateDirect(256*256*4)
                glReadPixels(0,0,256,256,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                assertEquals(GL_NO_ERROR,glGetError())
                return ByteArray(pixels.capacity()).also { pixels.get(it) }
            }
            for (phase in listOf(0f,1.7f,3.8f)) {
                val cpu=render(false,phase)
                val gpu=render(true,phase)
                val different=cpu.indices.count { kotlin.math.abs((cpu[it].toInt() and 255)-(gpu[it].toInt() and 255)) > 8 }
                assertTrue(different < cpu.size/100,"horse phase $phase differs in $different channels")
            }
        } finally {
            Materials.gpuSkinning=true
            GlbModels.dispose()
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    @Test fun heroMatchesCpuSkinning() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val window = glfwCreateWindow(256,256,"skinning comparison",0,0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0,0,256,256)
            glEnable(GL_DEPTH_TEST)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(Matrix4f().ortho(-1.3f,1.3f,-.1f,2.5f,.1f,10f).get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glLoadMatrixf(Matrix4f().lookAt(0f,1.2f,-4f,0f,1.2f,0f,0f,1f,0f).get(FloatArray(16)))
            Materials.frame(Vector3f(0f,1.2f,-4f),defaultSkyState(),defaultWeatherState())
            assumeTrue(Materials.gpuSkinning)
            val hero = Player()
            fun render(gpu: Boolean): ByteArray {
                Materials.gpuSkinning=gpu
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                hero.drawBody()
                val pixels=ByteBuffer.allocateDirect(256*256*4)
                glReadPixels(0,0,256,256,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                assertEquals(GL_NO_ERROR,glGetError())
                return ByteArray(pixels.capacity()).also { pixels.get(it) }
            }
            val cpu=render(false)
            val gpu=render(true)
            val significant = cpu.indices.count { kotlin.math.abs((cpu[it].toInt() and 255)-(gpu[it].toInt() and 255)) > 8 }
            assertTrue(significant < cpu.size / 100, "CPU and GPU renders differ in $significant channels")
        } finally {
            Materials.gpuSkinning=true
            GlbModels.dispose()
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
