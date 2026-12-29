package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryUtil
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityFacadeWorldRenderTest {
    @Test fun surveyedStreetBeforeAndAfter() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=1024; val h=720
        val window=glfwCreateWindow(w,h,"city facades",0,0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        val parcel=CityFacadeParcel.read(CityKey(0,0)).first { it.plot() != null }
        val a=parcel.q[parcel.front]; val b=parcel.q[(parcel.front+1)%4]
        val x=(a[0]+b[0])/2; val z=(a[1]+b[1])/2
        val dx=x-parcel.x; val dz=z-parcel.z
        val len=hypot(dx,dz)
        val eye=Vector3f(x+dx/len*22f-dz/len*5f,8.5f,z+dz/len*22f+dx/len*5f)
        val target=Vector3f(x,5.2f,z)
        try {
            glEnable(GL_DEPTH_TEST)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f).get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glLoadMatrixf(Matrix4f().lookAt(eye,target,Vector3f(0f,1f,0f)).get(FloatArray(16)))
            CityLighting().use { lighting -> for (enabled in listOf(false,true)) CityStream("city-full",enabled).use { stream ->
                CityLandscape().use { terrain ->
                    val deadline=System.nanoTime()+60_000_000_000L
                    var frames=0
                    do {
                        glClearColor(.70f,.77f,.77f,1f)
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        lighting.begin(1f,RenderQuality.HIGH)
                        assertTrue(lighting.available,"City shader failed to compile")
                        terrain.draw(eye,.1f)
                        stream.draw(eye,.1f,RenderQuality.HIGH)
                        lighting.end()
                        frames++
                        Thread.sleep(8)
                    } while (System.nanoTime() < deadline &&
                        (frames < 30 || stream.loadedCount() < 8 || enabled && !stream.isDetailed(CityKey(0,0))))
                    assertTrue(stream.loadedCount() >= 8)
                    if (enabled) assertTrue(stream.isDetailed(CityKey(0,0)),stream.status())
                    if (enabled) assertTrue(stream.detailedCount() > 0,stream.status())
                    assertEquals(0,stream.failed)
                    assertEquals(GL_NO_ERROR,glGetError())
                    val pixels=MemoryUtil.memAlloc(w*h*4)
                    try {
                        glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                        val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                        for (y in 0 until h) for (xx in 0 until w) {
                            val i=(y*w+xx)*4
                            image.setRGB(xx,h-1-y,((pixels.get(i).toInt() and 255) shl 16) or
                                ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                        }
                        val dir=File("build/reports").apply { mkdirs() }
                        ImageIO.write(image,"png",File(dir,"city-7b-${if (enabled) "after" else "before"}.png"))
                    } finally { MemoryUtil.memFree(pixels) }
                    val times=ArrayList<Double>()
                    repeat(24) {
                        glFinish()
                        val start=System.nanoTime()
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        lighting.begin(1f,RenderQuality.HIGH)
                        terrain.draw(eye,.1f)
                        stream.draw(eye,.1f,RenderQuality.HIGH)
                        lighting.end()
                        glFinish()
                        times.add((System.nanoTime()-start)/1e6)
                    }
                    val sorted=times.sorted()
                    val heap=(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1024/1024
                    println("city facades=$enabled: mean=${"%.2f".format(times.average())} ms, " +
                        "p95=${"%.2f".format(sorted[(sorted.size*.95).toInt()])} ms, " +
                        "heap=$heap MiB, chunks=${stream.loadedCount()}, detailed=${stream.detailedCount()}")
                    if (enabled) for ((name,day,quality) in listOf(
                        Triple("night",0f,RenderQuality.HIGH),Triple("low",1f,RenderQuality.LOW))) {
                        glClearColor(.055f+(.70f-.055f)*day,.078f+(.77f-.078f)*day,.12f+(.77f-.12f)*day,1f)
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        lighting.begin(day,quality)
                        terrain.draw(eye,.1f)
                        stream.draw(eye,.1f,quality)
                        lighting.end()
                        assertEquals(GL_NO_ERROR,glGetError())
                        val pixels=MemoryUtil.memAlloc(w*h*4)
                        try {
                            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                            val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                            for (y in 0 until h) for (xx in 0 until w) {
                                val i=(y*w+xx)*4
                                image.setRGB(xx,h-1-y,((pixels.get(i).toInt() and 255) shl 16) or
                                    ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                            }
                            ImageIO.write(image,"png",File("build/reports/city-7b-$name.png"))
                        } finally { MemoryUtil.memFree(pixels) }
                    }
                }
            } }
        } finally {
            glfwDestroyWindow(window)
            GL.setCapabilities(null)
            glfwTerminate()
        }
    }
}
