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
import kotlin.test.Test
import kotlin.test.assertEquals

class CityPopulationPreviewTest {
    @Test fun marketPopulation() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=960
        val h=540
        val window=glfwCreateWindow(w,h,"city population preview",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            val place=CityPlaces.all.first { it.kind==CityPlaces.Kind.FISH }
            val x=place.door.x+place.nx*7f
            val z=place.door.z+place.nz*7f
            val y=CityTerrain.walkingHeight(x,z)+1.8f
            val camera=Vector3f(x,y,z)
            val target=Vector3f(place.door.x,y-.4f,place.door.z)
            val view=Matrix4f().lookAt(camera,target,Vector3f(0f,1f,0f))
            val projection=Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f)
            val sim=CityResidents()
            sim.update(0,780.0,0f,emptyList())
            val residents=Residents().apply {
                cityWorld=true
                applyCivilians(sim.snapshots())
                applyGuards(CityRoutes.guards.mapIndexed { i,r ->
                    val (p,yaw)=r.sample(780.0)
                    EntitySnapshot(2300L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,
                        WorldRules.CITY_GUARD_TYPE,0,3)
                },780.0)
                update(780.0)
            }
            CityLighting().use { lighting -> CityLandscape().use { terrain ->
                CityStream("city-full").use { city ->
                    glViewport(0,0,w,h)
                    glEnable(GL_DEPTH_TEST)
                    glDisable(GL_LIGHTING)
                    glMatrixMode(GL_PROJECTION)
                    glLoadMatrixf(projection.get(FloatArray(16)))
                    glMatrixMode(GL_MODELVIEW)
                    glLoadMatrixf(view.get(FloatArray(16)))
                    val vp=Matrix4f(projection).mul(view)
                    val drawTimes=mutableListOf<Double>()
                    repeat(45) { frame ->
                        glClearColor(.7f,.77f,.77f,1f)
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        lighting.begin(1f,RenderQuality.current,camera)
                        terrain.draw(camera,.1f)
                        city.draw(camera,.1f)
                        lighting.end()
                        glDisable(GL_TEXTURE_2D)
                        val start=System.nanoTime()
                        residents.draw(1f,view=vp,eye=camera)
                        glFinish()
                        if (frame>=25) drawTimes.add((System.nanoTime()-start)/1_000_000.0)
                        Thread.sleep(5)
                    }
                    drawTimes.sort()
                    println("City crowd draw ms p50=${drawTimes[10]} p95=${drawTimes[18]}")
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
                        val file=File("build/reports/city-population-market.png")
                        file.parentFile.mkdirs()
                        ImageIO.write(image,"png",file)
                    } finally { MemoryUtil.memFree(pixels) }
                }
            } }
        } finally {
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
