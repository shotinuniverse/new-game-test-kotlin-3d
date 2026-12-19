package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class LandscapeRenderTest {
    @Test fun landscapes() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val w = 1024
        val h = 576
        val win = glfwCreateWindow(w,h,"preview",0,0)
        check(win != 0L)
        glfwMakeContextCurrent(win)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION)
        val projection = Matrix4f().perspective(1.134f,w.toFloat()/h,0.1f,200f)
        glLoadMatrixf(projection.get(FloatArray(16)))
        glMatrixMode(GL_MODELVIEW)
        val terrain = TerrainChunks()
        fun shot(name: String, eye: Vector3f, look: Vector3f, time: Float): BufferedImage {
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val view = Matrix4f().lookAt(eye,look,Vector3f(0f,1f,0f))
            glLoadMatrixf(view.get(FloatArray(16)))
            terrain.draw(eye,time,Matrix4f(projection).mul(view))
            terrain.drawWater(time,eye)
            assertEquals(0,glGetError())
            val data = ByteBuffer.allocateDirect(w*h*4)
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,data)
            val img = BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
            for(y in 0 until h) for(x in 0 until w) img.setRGB(x,h-y-1,data.int ushr 8)
            ImageIO.write(img,"png",File("build/$name.png"))
            return img
        }
        try {
            val eye = Vector3f(0f,1.75f,-7f)
            val look = Vector3f(-6f,0.9f,-16f)
            val start = shot("shore",eye,look,5f)
            val later = shot("shore-later",eye,look,25f)
            fun changed(rows: IntRange) = rows.sumOf { y ->
                (280..750).count { x -> start.getRGB(x,y) != later.getRGB(x,y) }
            }
            assertTrue(changed(5..75) > 1000, "Clouds should drift across a fixed view")
            assertTrue(changed(330..375) > 1000, "Water should move at the lake centre")
            shot("woods",Vector3f(-6f,1.5f,1f),Vector3f(-13f,1f,6f),12f)
            shot("spawn",Vector3f(0f,2.2f,4f),Vector3f(0f,1.24f,0f),1f)
        } finally {
            terrain.dispose()
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
