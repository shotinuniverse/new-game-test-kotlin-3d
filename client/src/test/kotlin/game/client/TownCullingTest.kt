package game.client

import org.joml.Matrix4f
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class TownCullingTest {
    @Test fun visibleGeometryMatchesUnculledTown() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val window=glfwCreateWindow(320,180,"town culling",0,0)
        check(window!=0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            Ui.init()
            glViewport(0,0,320,180)
            glEnable(GL_DEPTH_TEST)
            val projection=Matrix4f().perspective(1.13f,320f/180f,.1f,200f)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(projection.get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            for (angle in 0 until 8) {
                val a=angle*6.2831853f/8f
                val view=Matrix4f().lookAt(0f,2f,39f,kotlin.math.sin(a),2f,39f+kotlin.math.cos(a),0f,1f,0f)
                glLoadMatrixf(view.get(FloatArray(16)))
                fun render(cull: Boolean): ByteArray {
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    TownRenderer.draw(30f,if(cull) Matrix4f(projection).mul(view) else null)
                    val buffer=ByteBuffer.allocateDirect(320*180*4)
                    glReadPixels(0,0,320,180,GL_RGBA,GL_UNSIGNED_BYTE,buffer)
                    assertEquals(GL_NO_ERROR,glGetError())
                    return ByteArray(buffer.capacity()).also(buffer::get)
                }
                assertContentEquals(render(false),render(true),"camera angle $angle")
            }
        } finally {
            Weathering.dispose()
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
