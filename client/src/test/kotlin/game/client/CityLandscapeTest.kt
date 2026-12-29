package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import game.shared.CitySites
import kotlin.math.sin
import kotlin.math.cos
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryUtil
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

class CityLandscapeTest {
    @Test fun landscapePreview() = render(false)

    @Test fun fullCityPreview() = render(true)

    @Test fun laboratorySitePreview() = render(true, CitySites.lab)

    @Test fun shopSitePreview() = render(true, CitySites.shop)

    private fun render(full: Boolean, site: CitySites.Site? = null) {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val w = 960
        val h = 540
        val window = glfwCreateWindow(w,h,"landscape preview",0,0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            CityLandscape().use { terrain ->
                val city = if (full) CityStream("city-full") else null
                val camera = if (site != null)
                    Vector3f(site.worldX+sin(site.angle)*22f,site.baseY+12f,site.worldZ-cos(site.angle)*22f)
                    else if (full) Vector3f(0f,65f,80f) else Vector3f(15f,70f,-5f)
                val target = if (site != null) Vector3f(site.worldX,site.baseY+2f,site.worldZ)
                    else if (full) Vector3f(0f,0f,-20f) else Vector3f(25f,0f,-95f)
                if (site != null) Ui.init()
                glViewport(0,0,w,h)
                glMatrixMode(GL_PROJECTION)
                glLoadMatrixf(Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f).get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW)
                glLoadMatrixf(Matrix4f().lookAt(camera,target,
                    Vector3f(0f,1f,0f)).get(FloatArray(16)))
                repeat(60) {
                    glClearColor(.70f,.77f,.77f,1f)
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    terrain.draw(camera,.1f)
                    city?.draw(camera,.1f)
                    if (site != null) CitySiteRenderer().draw(camera)
                    if (full) Thread.sleep(4)
                }
                assertEquals(GL_NO_ERROR,glGetError())
                val pixels = MemoryUtil.memAlloc(w*h*4)
                try {
                    glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                    val image = BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                    for (y in 0 until h) for (x in 0 until w) {
                        val i = (y*w+x)*4
                        image.setRGB(x,h-1-y, ((pixels.get(i).toInt() and 255) shl 16) or
                            ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                    }
                    val file = File(when (site) {
                        CitySites.lab -> "build/reports/city-lab.png"
                        CitySites.shop -> "build/reports/city-shop.png"
                        else -> if (full) "build/reports/city-full.png" else "build/reports/city-landscape.png"
                    })
                    file.parentFile.mkdirs()
                    ImageIO.write(image,"png",file)
                } finally {
                    MemoryUtil.memFree(pixels)
                    city?.close()
                }
            }
        } finally {
            if (site != null) {
                Ui.dispose()
                TownRenderer.dispose()
            }
            glfwDestroyWindow(window)
            GL.setCapabilities(null)
            glfwTerminate()
        }
    }
}
