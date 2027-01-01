package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import game.shared.CitySites
import game.shared.CityStreets
import game.shared.CityPlaces
import kotlin.math.abs
import kotlin.math.hypot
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

class CityRoadSurveyTest {
    @Test fun centralEye() = render(true)
    @Test fun overhead() = render(true,overhead=true)
    @Test fun cityBlock() = render(true,block=true)
    @Test fun junction() = render(true,junction=true)
    @Test fun marketDecor() = render(true,placeKind=CityPlaces.Kind.BAKERY)
    @Test fun civicDecor() = render(true,placeKind=CityPlaces.Kind.TOWN_HALL)
    @Test fun nightDecor() = render(true,placeKind=CityPlaces.Kind.BAKERY,night=true)

    private fun junctionPoint(): Pair<Float,Float> {
        var best=Float.MAX_VALUE
        var result=0f to 0f
        for (a in CityStreets.streets.filter { it.primary }) for (b in CityStreets.streets.filter { !it.primary })
            for ((p,q) in a.points.zipWithNext()) for ((r,s) in b.points.zipWithNext()) {
                val dx=q.x-p.x
                val dz=q.z-p.z
                val ex=s.x-r.x
                val ez=s.z-r.z
                val det=dx*ez-dz*ex
                if (abs(det)<.01f) continue
                val t=((r.x-p.x)*ez-(r.z-p.z)*ex)/det
                val u=((r.x-p.x)*dz-(r.z-p.z)*dx)/det
                if (t !in 0f..1f || u !in 0f..1f) continue
                val x=p.x+t*dx
                val z=p.z+t*dz
                val distance=hypot(x-165f,z-330f)
                if (distance<best) { best=distance; result=x to z }
            }
        check(best<Float.MAX_VALUE)
        return result
    }

    

    @Test fun laboratorySitePreview() = render(true, CitySites.lab)

    @Test fun shopSitePreview() = render(true, CitySites.shop)

    private fun render(full: Boolean, site: CitySites.Site? = null, overhead: Boolean = false,
        block: Boolean = false, junction: Boolean = false, placeKind: CityPlaces.Kind? = null, night: Boolean = false) {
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
                val crossing=if (junction) junctionPoint() else 0f to 0f
                val place=placeKind?.let { kind -> CityPlaces.all.first { it.kind==kind } }
                val camera = if (place!=null) Vector3f(place.door.x+place.nx*16f+place.nz*4f,8f,
                    place.door.z+place.nz*16f-place.nx*4f)
                    else if (junction) Vector3f(crossing.first+2f,38f,crossing.second+8f)
                    else if (block) Vector3f(165f,105f,390f) else if (overhead) Vector3f(36f,36f,43f) else if (site != null)
                    Vector3f(site.worldX+sin(site.angle)*22f,site.baseY+1.65f,site.worldZ-cos(site.angle)*22f)
                    else if (full) Vector3f(52f,1.65f,-430f) else Vector3f(15f,70f,-5f)
                val target = if (place!=null) Vector3f(place.door.x,2f,place.door.z)
                    else if (junction) Vector3f(crossing.first,0f,crossing.second)
                    else if (block) Vector3f(165f,0f,330f) else if (overhead) Vector3f(0f,2f,0f) else if (site != null) Vector3f(site.worldX,site.baseY+1.65f,site.worldZ)
                    else if (full) Vector3f(56f,1.65f,-455f) else Vector3f(25f,0f,-95f)
                if (site != null) Ui.init()
                glViewport(0,0,w,h)
                glMatrixMode(GL_PROJECTION)
                glLoadMatrixf(Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f).get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW)
                glLoadMatrixf(Matrix4f().lookAt(camera,target,
                    Vector3f(0f,1f,0f)).get(FloatArray(16)))
                val lighting=CityLighting()
                repeat(if (block || place!=null) 180 else 60) {
                    glClearColor(.70f,.77f,.77f,1f)
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    if (night) lighting.begin(0f,RenderQuality.HIGH,camera)
                    terrain.draw(camera,.1f)
                    city?.draw(camera,.1f)
                    if (night) lighting.end()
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
                    val file = File(if (night) "build/reports/eye-decor-night.png"
                        else if (placeKind!=null) "build/reports/eye-decor-${placeKind.name.lowercase()}.png"
                        else if (junction) "build/reports/eye-junction.png" else if (block) "build/reports/eye-city-block.png" else if (overhead) "build/reports/eye-overhead.png" else when (site) {
                        CitySites.lab -> "build/reports/eye-lab.png"
                        CitySites.shop -> "build/reports/eye-shop.png"
                        else -> if (full) "build/reports/eye-road.png" else "build/reports/city-landscape.png"
                    })
                    file.parentFile.mkdirs()
                    ImageIO.write(image,"png",file)
                } finally {
                    MemoryUtil.memFree(pixels)
                    city?.close()
                    lighting.close()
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


