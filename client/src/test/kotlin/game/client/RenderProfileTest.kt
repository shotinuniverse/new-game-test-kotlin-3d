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
import kotlin.test.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue

class RenderProfileTest {
    @Test fun courtyard() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val win=glfwCreateWindow(1280,720,"profile",0,0)
        check(win!=0L)
        glfwMakeContextCurrent(win)
        val caps=GL.createCapabilities()
        val scene=ScenePass()
        var terrain=TerrainChunks()
        val previous=RenderQuality.current
        val horses=StableHorses()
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
            for (profile in RenderQuality.entries.reversed()) {
                terrain.dispose()
                terrain=TerrainChunks()
                RenderQuality.current=profile
                val times=mutableListOf<Double>()
                var gpu=0.0
                var cpu=0.0
                var memory=0L
                val projection=Matrix4f().perspective(1.134f,16f/9f,.1f,200f)
                glMatrixMode(GL_PROJECTION)
                glLoadMatrixf(projection.get(FloatArray(16)))
                glMatrixMode(GL_MODELVIEW)
                repeat(56) { i ->
                    val eye=Vector3f(4f+i*.03f,2.15f,15.6f)
                    val view=Matrix4f().lookAt(eye,Vector3f(15f,2f,15.6f),Vector3f(0f,1f,0f))
                    glLoadMatrixf(view.get(FloatArray(16)))
                    val t=i/60f
                    val start=System.nanoTime()
                    val startCpu=if(bean.isCurrentThreadCpuTimeSupported) bean.currentThreadCpuTime else 0L
                    val used=bytes()
                    if(query!=0) glBeginQuery(GL_TIME_ELAPSED,query)
                    scene.begin(1280,720,sky.daylight,0f)
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    SunMap.render(eye,sky,weather,actors)
                    assertEquals(GL_NO_ERROR, glGetError(), "$profile / shadow map")
                    terrain.draw(eye,t,Matrix4f(projection).mul(view),sky=sky,weather=weather)
                    Materials.frame(eye,sky,weather)
                    assertEquals(GL_NO_ERROR, glGetError(), "$profile / material shader")
                    StableRenderer.draw(t)
                    horses.update(1f/60f)
                    horses.drawFree()
                    terrain.drawWater(t,eye,sky,weather)
                    scene.finish()
                    if(query!=0) glEndQuery(GL_TIME_ELAPSED)
                    glFinish()
                    if(i>=24) {
                        times+=(System.nanoTime()-start)/1e6
                        if(bean.isCurrentThreadCpuTimeSupported) cpu+=(bean.currentThreadCpuTime-startCpu)/1e6
                        memory+=bytes()-used
                        if(query!=0) gpu+=glGetQueryObjectui64(query,GL_QUERY_RESULT)/1e6
                    }
                    assertEquals(GL_NO_ERROR, glGetError(), "$profile / frame $i")
                }
                println("$profile fps=${1000/times.average()} p95ms=${times.sorted()[30]} cpuMs=${cpu/32} gpuMs=${gpu/32} bytes=${memory/32}")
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
