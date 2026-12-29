package game.client

import game.shared.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryUtil
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** Opt-in fixed-camera evidence. Uses the real day schedule without changing the game setting. */
@EnabledIfEnvironmentVariable(named="CITY_ACCEPTANCE_FRAMES",matches="1")
class CityAcceptanceFramesTest {
    @Test fun capture() {
        val dir=File("build/reports/city-acceptance").apply { mkdirs() }
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=1280; val h=720
        val window=glfwCreateWindow(w,h,"city acceptance",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            CityLighting().use { lighting -> CityLandscape().use { terrain -> CityStream("city-full").use { stream ->
                val sites=CitySiteRenderer()
                val vp=Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f)
                glViewport(0,0,w,h)
                glEnable(GL_DEPTH_TEST)
                for ((site,kind) in listOf("market" to CityPlaces.Kind.FISH,"town-hall" to CityPlaces.Kind.TOWN_HALL)) {
                    val place=CityPlaces.all.first { it.kind==kind }
                    val x=place.door.x+place.nx*10f
                    val z=place.door.z+place.nz*10f
                    val y=CityTerrain.walkingHeight(x,z)+2.1f
                    val eye=Vector3f(x,y,z)
                    val view=Matrix4f().lookAt(eye,Vector3f(place.door.x,y-.4f,place.door.z),Vector3f(0f,1f,0f))
                    val frustum=Matrix4f(vp).mul(view)
                    val loaded: (Float,Float)->Boolean = { a,b -> stream.isLoaded(a,b) && terrain.isLoaded(a,b) }
                    repeat(100) {
                        glMatrixMode(GL_PROJECTION); glLoadMatrixf(vp.get(FloatArray(16)))
                        glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                        terrain.draw(eye,.1f); stream.draw(eye,.1f)
                        Thread.sleep(5)
                    }
                    check(loaded(x,z)) { "Camera chunk not ready for $site" }
                    for ((label,hour) in listOf("morning" to 7,"day" to 13,"evening" to 19,"night" to 2)) {
                        val millis=hour*60_000L
                        val daylight=WorldTime.daylight(millis)
                        val sim=CityResidents(forceDay=false)
                        sim.update(0,millis/1000.0,0f,emptyList(),listOf(CityPoint(x,z)))
                        val states=sim.snapshots(CityPoint(x,z))
                        val people=Residents().apply {
                            cityWorld=true
                            applyCivilians(states.filter { it.type==WorldRules.TOWN_RESIDENT_TYPE })
                            applyGuards(CityRoutes.guards.mapIndexed { i,route ->
                                val (p,yaw)=route.sample(millis/1000.0)
                                EntitySnapshot(2300L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,
                                    WorldRules.CITY_GUARD_TYPE,0,3)
                            })
                            update(0.0)
                        }
                        val animals=Cats().apply { applySnapshot(states) }
                        val traffic=CityCarriageRenderer().apply { apply(states) }
                        glClearColor(.055f+daylight*.645f,.078f+daylight*.692f,.12f+daylight*.65f,1f)
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        lighting.begin(daylight,RenderQuality.HIGH,eye)
                        terrain.draw(eye,.1f); stream.draw(eye,.1f)
                        lighting.end()
                        sites.draw(eye)
                        people.draw(0f,true,frustum,eye,loaded)
                        animals.draw(frustum,eye,loaded)
                        traffic.draw(eye,frustum,loaded)
                        glFinish()
                        val pixels=MemoryUtil.memAlloc(w*h*4)
                        try {
                            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                            val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                            for (py in 0 until h) for (px in 0 until w) {
                                val i=(py*w+px)*4
                                image.setRGB(px,h-1-py,((pixels.get(i).toInt() and 255) shl 16) or
                                    ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                            }
                            ImageIO.write(image,"png",File(dir,"${site}-${label}.png"))
                        } finally { MemoryUtil.memFree(pixels) }
                    }
                }
                CityCrowdModels.dispose()
            } } }
        } finally {
            GlbModels.dispose(); ObjModels.dispose()
            glfwDestroyWindow(window); GL.setCapabilities(null); glfwTerminate()
        }
    }

    @Test fun coverageMap() {
        val dir=File("build/reports/city-acceptance").apply { mkdirs() }
        val points=CityStreets.streets.flatMap { it.points }
        val minX=points.minOf { it.x }; val maxX=points.maxOf { it.x }
        val minZ=points.minOf { it.z }; val maxZ=points.maxOf { it.z }
        val w=1600; val h=1100; val margin=55
        val scale=minOf((w-2f*margin)/(maxX-minX),(h-2f*margin)/(maxZ-minZ))
        fun x(v: Float)=(margin+(v-minX)*scale).toInt()
        fun z(v: Float)=(margin+(v-minZ)*scale).toInt()
        val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
        val g=image.createGraphics()
        try {
            g.color=Color(36,42,40); g.fillRect(0,0,w,h)
            for (street in CityStreets.streets) {
                g.color=if (street.primary) Color(207,173,115) else Color(111,126,122)
                g.stroke=java.awt.BasicStroke(if (street.primary) 3f else 1.4f)
                for ((a,b) in street.points.zipWithNext()) g.drawLine(x(a.x),z(a.z),x(b.x),z(b.z))
            }
            g.color=Color(211,108,77)
            for (place in CityPlaces.all) g.fillOval(x(place.door.x)-3,z(place.door.z)-3,6,6)
            g.color=Color.WHITE
            g.drawString("Город · золотой — главные улицы · серый — переулки · красный — общественные места",20,25)
        } finally { g.dispose() }
        ImageIO.write(image,"png",File(dir,"coverage.png"))
    }
}
