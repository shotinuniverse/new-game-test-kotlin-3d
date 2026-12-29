package game.client

import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.joml.Matrix4f
import org.lwjgl.system.MemoryUtil
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityStreamTest {
    @Test fun rapidRelocationCancelsObsoleteChunks() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window=glfwCreateWindow(96,96,"city cancellation",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            CityStream("city-full").use { stream ->
                val camera=Vector3f()
                repeat(48) { i ->
                    camera.set(if (i%2==0) -500f else 600f,18f,if (i%3==0) 150f else -200f)
                    stream.draw(camera,.1f,RenderQuality.HIGH)
                    assertTrue(stream.loadedCount()<=96)
                    Thread.sleep(2)
                }
                camera.set(0f,18f,0f)
                val deadline=System.nanoTime()+15_000_000_000L
                while ((stream.loadedCount()<8 || stream.pendingCount()>0 || stream.queuedCount()>0) &&
                    System.nanoTime()<deadline) {
                    stream.draw(camera,.1f,RenderQuality.HIGH)
                    Thread.sleep(5)
                }
                assertTrue(stream.loadedCount()>=8,stream.status())
                assertEquals(0,stream.pendingCount(),stream.status())
                assertEquals(0,stream.queuedCount(),stream.status())
                assertEquals(0,stream.failed)
                assertEquals(GL_NO_ERROR,glGetError())
            }
        } finally {
            glfwDestroyWindow(window)
            GL.setCapabilities(null)
            glfwTerminate()
        }
    }

    @Test fun negativeCoordinatesUseFloor() {
        assertEquals(CityKey(-1, -2), CityKey.at(-.01f, -64.01f))
        assertEquals(CityKey(0, 1), CityKey.at(0f, 64f))
    }

    @Test fun loadEvictAndReturn() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(96, 96, "city streaming test", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            CityStream().use { stream ->
                val camera = Vector3f(0f, 30f, 0f)
                fun settle() {
                    repeat(160) {
                        stream.draw(camera, .1f)
                        Thread.sleep(3)
                    }
                }
                settle()
                assertTrue(stream.loadedCount() in 1..96)
                assertEquals(GL_NO_ERROR, glGetError())
                camera.set(900f, 30f, 900f)
                settle()
                assertEquals(0, stream.loadedCount())
                camera.set(0f, 30f, 0f)
                settle()
                assertTrue(stream.loadedCount() > 0)
                assertEquals(0, stream.failed)
                assertEquals(GL_NO_ERROR, glGetError())
            }
        } finally {
            glfwDestroyWindow(window)
            GL.setCapabilities(null)
            glfwTerminate()
        }
    }

    @Test fun previewSection() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val w = 960
        val h = 540
        val window = glfwCreateWindow(w, h, "city preview", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            CityStream().use { stream ->
                val camera = Vector3f(0f, 65f, 80f)
                glViewport(0,0,w,h)
                glEnable(GL_DEPTH_TEST)
                glMatrixMode(GL_PROJECTION)
                glLoadMatrixf(Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,200f).get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW)
                glLoadMatrixf(Matrix4f().lookAt(camera, Vector3f(0f,30f,20f),
                    Vector3f(0f,1f,0f)).get(FloatArray(16)))
                repeat(140) {
                    glClearColor(.70f,.77f,.77f,1f)
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    glColor3f(.48f,.46f,.39f)
                    glBegin(GL_QUADS)
                    glVertex3f(-500f,-.04f,-500f)
                    glVertex3f(-500f,-.04f,500f)
                    glVertex3f(500f,-.04f,500f)
                    glVertex3f(500f,-.04f,-500f)
                    glEnd()
                    stream.draw(camera,.1f)
                    Thread.sleep(3)
                }
                assertTrue(stream.loadedCount() > 0)
                assertEquals(GL_NO_ERROR, glGetError())
                val pixels = MemoryUtil.memAlloc(w*h*4)
                try {
                    glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                    val image = BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                    for (y in 0 until h) for (x in 0 until w) {
                        val i = (y*w+x)*4
                        image.setRGB(x,h-1-y, ((pixels.get(i).toInt() and 255) shl 16) or
                            ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                    }
                    val output = File("build/reports/city-stage-2.png")
                    output.parentFile.mkdirs()
                    ImageIO.write(image,"png",output)
                } finally { MemoryUtil.memFree(pixels) }
            }
        } finally {
            glfwDestroyWindow(window)
            GL.setCapabilities(null)
            glfwTerminate()
        }
    }
}
