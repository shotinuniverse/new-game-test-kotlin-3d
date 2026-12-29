package game.client

import game.shared.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryUtil
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.*
import kotlin.test.*

class CityCarriagePreviewTest {
    @Test fun marketDelivery() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=960; val h=540
        val window=glfwCreateWindow(w,h,"city carriage preview",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            val circuit=CityCarriages.circuit
            val pose=circuit.pose(circuit.stops[0].distance,0f)
            val b=pose.body
            val cameraPoint=(0 until 32).map { i ->
                val a=b.yaw+(.35f+i*2*PI.toFloat()/32)
                CityPoint(b.x+sin(a)*5.5f,b.z+cos(a)*5.5f)
            }.first { CityDecor.canStand(it.x,it.z,.5f) &&
                CityRoutes.clearLine(it,CityPoint(b.x,b.z)) }
            val x=cameraPoint.x
            val z=cameraPoint.z
            val camera=Vector3f(x,CityTerrain.walkingHeight(x,z)+2.4f,z)
            val view=Matrix4f().lookAt(camera,Vector3f(b.x,CityTerrain.walkingHeight(b.x,b.z)+1f,b.z),Vector3f(0f,1f,0f))
            val projection=Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f)
            val vp=Matrix4f(projection).mul(view)
            val renderer=CityCarriageRenderer()
            renderer.apply(listOf(EntitySnapshot(6000,b.x,0f,b.z,b.yaw,CityCarriages.FREIGHT,1,1,vehicle=pose)))
            CityLighting().use { lighting -> CityLandscape().use { terrain -> CityStream("city-full").use { city ->
                glViewport(0,0,w,h); glEnable(GL_DEPTH_TEST)
                glMatrixMode(GL_PROJECTION); glLoadMatrixf(projection.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                repeat(45) {
                    glClearColor(.7f,.77f,.77f,1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    lighting.begin(1f,RenderQuality.current,camera)
                    terrain.draw(camera,.1f); city.draw(camera,.1f); lighting.end()
                    glDisable(GL_TEXTURE_2D)
                    renderer.draw(camera,vp,city::isLoaded)
                    glFinish()
                }
                assertEquals(GL_NO_ERROR,glGetError())
                val pixels=MemoryUtil.memAlloc(w*h*4)
                try {
                    glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                    val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                    for (py in 0 until h) for (px in 0 until w) {
                        val i=(py*w+px)*4
                        image.setRGB(px,h-1-py,((pixels.get(i).toInt() and 255) shl 16) or
                            ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                    }
                    val file=File("build/reports/city-carriage-market.png")
                    file.parentFile.mkdirs(); ImageIO.write(image,"png",file)
                } finally { MemoryUtil.memFree(pixels) }
            } } }
        } finally { glfwDestroyWindow(window); glfwTerminate() }
    }
}
