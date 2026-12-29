package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityFacadeRenderTest {
    @Test fun streetAndCourtyard() {
        assumeTrue(!GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val width=1024
        val height=720
        val window=glfwCreateWindow(width,height,"city facade samples",0,0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        val gallery=CityFacadeGallery()
        try {
            glEnable(GL_DEPTH_TEST)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(Matrix4f().perspective(Math.toRadians(65.0).toFloat(),width.toFloat()/height,
                .1f,200f).get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glClearColor(.70f,.77f,.77f,1f)
            val views=listOf(
                Vector3f(-22f,2f,0f) to Vector3f(-10f,5f,-10f),
                Vector3f(22f,2f,0f) to Vector3f(9f,5f,10f),
                Vector3f(18f,4f,25f) to Vector3f(-9f,4f,30f),
                Vector3f(36f,36f,43f) to Vector3f(0f,2f,0f)
            )
            for ((i,view) in views.withIndex()) for (blocks in listOf(true,false)) {
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                glLoadMatrixf(Matrix4f().lookAt(view.first,view.second,Vector3f(0f,1f,0f)).get(FloatArray(16)))
                gallery.draw(blocks)
                assertEquals(GL_NO_ERROR,glGetError())
                val pixels=ByteBuffer.allocateDirect(width*height*4)
                glReadPixels(0,0,width,height,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                val image=BufferedImage(width,height,BufferedImage.TYPE_INT_RGB)
                for (y in 0 until height) for (x in 0 until width)
                    image.setRGB(x,height-1-y,pixels.getInt((y*width+x)*4).ushr(8))
                val colors=HashSet<Int>()
                for (y in 0 until height step 8) for (x in 0 until width step 8) colors.add(image.getRGB(x,y))
                assertTrue(colors.size > 2, "Empty view ${i+1}, blocks=$blocks")
                val suffix=if (blocks) "blocks" else "facade"
                ImageIO.write(image,"png",File("build/city-$suffix-${i+1}.png"))
            }
            for (page in 1 until CityFacadeSamples.PAGES) {
                gallery.changePage(1)
                assertEquals(page,gallery.page)
                for (i in if (page <= 2) listOf(0,3) else listOf(3)) {
                    val view=views[i]
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    glLoadMatrixf(Matrix4f().lookAt(view.first,view.second,Vector3f(0f,1f,0f)).get(FloatArray(16)))
                    gallery.draw()
                    assertEquals(GL_NO_ERROR,glGetError())
                    val pixels=ByteBuffer.allocateDirect(width*height*4)
                    glReadPixels(0,0,width,height,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                    val image=BufferedImage(width,height,BufferedImage.TYPE_INT_RGB)
                    for (y in 0 until height) for (x in 0 until width)
                        image.setRGB(x,height-1-y,pixels.getInt((y*width+x)*4).ushr(8))
                    val name=if (page <= 2) "city-variants-$page-${i+1}" else "city-catalog-$page"
                    ImageIO.write(image,"png",File("build/$name.png"))
                }
            }
            gallery.changePage(1)
            assertEquals(0,gallery.page)
        } finally {
            gallery.close()
            TownRenderer.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
