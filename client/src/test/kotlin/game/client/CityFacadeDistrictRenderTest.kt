package game.client

import game.shared.CityTerrain
import game.shared.CityBuildings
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
import kotlin.math.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityFacadeDistrictRenderTest {
    @Test fun cornerCourtyardAndQuay() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        val keys=javaClass.getResourceAsStream("/city-facades/index.txt")!!.bufferedReader().use { it.readLines() }
        val parcels=keys.flatMap { name ->
            val p=name.split('_').map { it.toInt() }
            CityFacadeParcel.read(CityKey(p[0],p[1]))
        }.filter { it.plot() != null }
        val corner=parcels.filter { p -> (0..3).any {
            (p.open[it] ushr 29) == 7 && (p.open[(it+1)%4] and 7) == 7
        } }.minBy { hypot(it.x,it.z) }
        fun yardEye(p: CityFacadeParcel): Vector3f? {
            val edge=(p.front+2)%4
            if (((p.open[edge] ushr 13) and 63) != 63) return null
            val a=p.q[edge]; val b=p.q[(edge+1)%4]
            val x=(a[0]+b[0])/2; val z=(a[1]+b[1])/2
            val dx=x-p.x; val dz=z-p.z; val len=hypot(dx,dz)
            for (distance in listOf(18f,14f,10f,7f)) {
                val ex=x+dx/len*distance; val ez=z+dz/len*distance
                if ((1..9).none { step ->
                    val t=step/10f
                    CityBuildings.blocked(ex+(x-ex)*t,ez+(z-ez)*t,.55f)
                }) return Vector3f(ex,7.5f,ez)
            }
            return null
        }
        val yard=parcels.sortedBy { hypot(it.x+240f,it.z+215f) }.first { yardEye(it) != null }
        val quay=parcels.filter { CityTerrain.bankDistance(it.x,it.z) in 4f..20f }
            .minBy { hypot(it.x-650f,it.z+80f) }
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=960; val h=600
        val window=glfwCreateWindow(w,h,"district facades",0,0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f).get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            CityLighting().use { lighting ->
                for ((name,parcel) in listOf("corner" to corner,"yard" to yard,"quay" to quay)) {
                    val edge=when (name) {
                        "yard" -> (parcel.front+2)%4
                        "quay" -> (0..3).minBy { i ->
                            val a=parcel.q[i]; val b=parcel.q[(i+1)%4]
                            CityTerrain.bankDistance((a[0]+b[0])/2,(a[1]+b[1])/2)
                        }
                        else -> (0..3).first {
                            (parcel.open[it] ushr 29) == 7 && (parcel.open[(it+1)%4] and 7) == 7
                        }
                    }
                    val a=parcel.q[edge]; val b=parcel.q[(edge+1)%4]
                    val x=if (name == "corner") b[0] else (a[0]+b[0])/2
                    val z=if (name == "corner") b[1] else (a[1]+b[1])/2
                    val dx=x-parcel.x; val dz=z-parcel.z; val len=hypot(dx,dz)
                    val offset=if (name == "quay") (0 until 32).minBy {
                        val angle=it*PI.toFloat()/16
                        CityTerrain.bankDistance(x+cos(angle)*22f,z+sin(angle)*22f)
                    } else -1
                    val eye=if (name == "yard") yardEye(parcel)!! else if (offset >= 0) {
                        val angle=offset*PI.toFloat()/16
                        Vector3f(x+cos(angle)*22f,7f,z+sin(angle)*22f)
                    } else {
                        val distance=if (name == "corner") 18f else 13f
                        Vector3f(x+dx/len*distance,9f,z+dz/len*distance)
                    }
                    val target=Vector3f(x,5f,z)
                    glLoadMatrixf(Matrix4f().lookAt(eye,target,Vector3f(0f,1f,0f)).get(FloatArray(16)))
                    CityStream("city-full").use { stream -> CityLandscape().use { terrain ->
                        val key=CityKey.at(parcel.x,parcel.z)
                        val deadline=System.nanoTime()+60_000_000_000L
                        var frames=0
                        do {
                            glClearColor(.70f,.77f,.77f,1f)
                            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                            lighting.begin(1f,RenderQuality.HIGH)
                            terrain.draw(eye,.1f)
                            stream.draw(eye,.1f,RenderQuality.HIGH)
                            lighting.end()
                            frames++
                            Thread.sleep(8)
                        } while (System.nanoTime()<deadline && (frames<30 || !stream.isDetailed(key)))
                        assertTrue(stream.isDetailed(key),"$name did not load")
                        for ((label,day) in listOf("day" to 1f,"night" to 0f)) {
                            glClearColor(.055f+(.70f-.055f)*day,.078f+(.77f-.078f)*day,.12f+(.77f-.12f)*day,1f)
                            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                            lighting.begin(day,RenderQuality.HIGH)
                            terrain.draw(eye,.1f)
                            stream.draw(eye,.1f,RenderQuality.HIGH)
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
                                val dir=File("build/reports").apply { mkdirs() }
                                ImageIO.write(image,"png",File(dir,"city-7b-$name-$label.png"))
                            } finally { MemoryUtil.memFree(pixels) }
                        }
                    } }
                }
            }
        } finally {
            glfwDestroyWindow(window)
            GL.setCapabilities(null)
            glfwTerminate()
        }
    }
}
