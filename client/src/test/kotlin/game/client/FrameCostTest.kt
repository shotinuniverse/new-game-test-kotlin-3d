package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL15.*
import org.lwjgl.opengl.GL33.*
import java.lang.management.ManagementFactory
import kotlin.test.Test
import org.junit.jupiter.api.Assumptions.assumeTrue

class FrameCostTest {
    @Test fun courtyard() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val win=glfwCreateWindow(1920,1080,"profile",0,0)
        check(win!=0L)
        glfwMakeContextCurrent(win)
        val caps=GL.createCapabilities()
        val scene=ScenePass()
        var terrain=TerrainChunks()
        val previous=RenderQuality.current
        val horses=StableHorses()
        val hero=Player()
        val residents=Residents()
        val query=if(caps.OpenGL33) glGenQueries() else 0
        val bean=ManagementFactory.getThreadMXBean()
        val alloc=(bean as? com.sun.management.ThreadMXBean)?.takeIf { it.isThreadAllocatedMemoryEnabled }
        fun bytes()=alloc?.getThreadAllocatedBytes(Thread.currentThread().threadId()) ?: 0L
        try {
            Ui.init()
            println("GPU=${glGetString(GL_RENDERER)} GL=${glGetString(GL_VERSION)}")
            glEnable(GL_DEPTH_TEST)
            val sky=defaultSkyState()
            val weather=defaultWeatherState()
            val actors=horses.all().map { DynamicShadows.Character(it.x,it.y,it.z,.82f,2f) }
            val profile=RenderQuality.HIGH
            for (omit in listOf("none","hero","horses","residents","shadows","town","none")) {
                terrain.dispose()
                terrain=TerrainChunks()
                RenderQuality.current=profile
                val costs=linkedMapOf<String,Long>()
                val times=mutableListOf<Double>()
                var gpu=0.0
                var cpu=0.0
                var memory=0L
                val projection=Matrix4f().perspective(1.134f,16f/9f,.1f,200f)
                glMatrixMode(GL_PROJECTION)
                glLoadMatrixf(projection.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW)
                repeat(56) { i ->
                    val eye=Vector3f(0f,2.15f,-4f)
                    val view=Matrix4f().lookAt(eye,Vector3f(0f,1.25f,0f),Vector3f(0f,1f,0f))
                    glLoadMatrixf(view.get(FloatArray(16)))
                    val t=i/60f
                    val start=System.nanoTime()
                    val startCpu=if(bean.isCurrentThreadCpuTimeSupported) bean.currentThreadCpuTime else 0L
                    val used=bytes()
                    if(query!=0) glBeginQuery(GL_TIME_ELAPSED,query)
                    var last=start
                    fun mark(name:String) {

                        val now=System.nanoTime()
                        if(i>=24) costs[name]=(costs[name]?:0L)+now-last
                        last=now
                    }
                    scene.begin(1920,1080,sky.daylight,0f,profile.sceneScale)
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    SunMap.render(eye,sky,weather,actors)
                    terrain.draw(eye,t,Matrix4f(projection).mul(view),sky=sky,weather=weather)
                    Materials.frame(eye,sky,weather)
                    mark("terrain")
                    if(omit!="shadows") DynamicShadows.draw(eye,sky,weather,actors)
                    mark("shadows")
                    CampRenderer.draw(t)
                    LaboratoryRenderer.draw(0)
                    mark("campLab")
                    if(omit!="town") TownRenderer.draw(view=Matrix4f(projection).mul(view))
                    mark("town")
                    StableRenderer.draw(t)
                    mark("stable")
                    horses.update(1f/60f)
                    val vp=Matrix4f(projection).mul(view)
                    if (omit!="horses") horses.drawFree(vp)
                    mark("horses")
                    if(omit!="residents") residents.draw(t,view=vp)
                    mark("residents")
                    if(omit!="hero") hero.drawBody()
                    mark("hero")
                    terrain.drawWater(t,eye,sky,weather)
                    mark("water")
                    scene.finish()
                    mark("resolve")
                    if(query!=0) glEndQuery(GL_TIME_ELAPSED)
                    glFinish()
                    if(i>=24) {
                        times+=(System.nanoTime()-start)/1e6
                        if(bean.isCurrentThreadCpuTimeSupported) cpu+=(bean.currentThreadCpuTime-startCpu)/1e6
                        memory+=bytes()-used
                        if(query!=0) gpu+=glGetQueryObjectui64(query,GL_QUERY_RESULT)/1e6
                    }
                    check(glGetError()==GL_NO_ERROR)
                }
                println(costs.mapValues { it.value/32e6 })
                println("omit=$omit fps=${1000/times.average()} p95ms=${times.sorted()[30]} cpuMs=${cpu/32} gpuMs=${gpu/32} bytes=${memory/32}")
            }
        } finally {
            RenderQuality.current=previous
            if(query!=0) glDeleteQueries(query)
            scene.dispose()
            terrain.dispose()
            Materials.dispose()
            GlbModels.dispose()
            ObjModels.dispose()
            Ui.dispose()
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
