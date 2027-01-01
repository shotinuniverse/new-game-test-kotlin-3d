package game.client

import game.shared.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryUtil
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import javax.imageio.ImageIO
import kotlin.math.*
import kotlin.test.Test

/** A short silent MJPEG recording of a camera crossing a 64 m chunk boundary. */
@EnabledIfEnvironmentVariable(named="CITY_ACCEPTANCE_FRAMES",matches="1")
class CityBoundaryVideoTest {
    @Test fun carriageTrip() {
        val dir=File("build/reports/city-acceptance").apply { mkdirs() }
        check(glfwInit()); glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=960; val h=540; val window=glfwCreateWindow(w,h,"city carriage trip",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            CityLighting().use { light -> CityLandscape().use { terrain -> CityStream("city-full").use { stream ->
                val sim=CityResidents(forceDay=false)
                val people=Residents().apply { cityWorld=true }
                val animals=Cats(); val traffic=CityCarriageRenderer()
                val projection=Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f)
                val pixels=MemoryUtil.memAlloc(w*h*4)
                glViewport(0,0,w,h); glEnable(GL_DEPTH_TEST)
                try {
                    CityMjpeg(File(dir,"carriage-trip.avi"),w,h,8).use { video ->
                        var wall=780.0
                        for (frame in -20 until 48) {
                            val initial=sim.snapshots().first { it.type==CityCarriages.FREIGHT }
                            val pose=initial.vehicle!!.body
                            val dx=sin(pose.yaw); val dz=cos(pose.yaw)
                            val x=pose.x-dx*6f+dz*3f
                            val z=pose.z-dz*6f-dx*3f
                            val eye=Vector3f(x,CityTerrain.walkingHeight(x,z)+3.1f,z)
                            val horse=initial.vehicle!!.horse
                            val view=Matrix4f().lookAt(eye,Vector3f(horse.x,eye.y-.8f,horse.z),Vector3f(0f,1f,0f))
                            val vp=Matrix4f(projection).mul(view)
                            glMatrixMode(GL_PROJECTION); glLoadMatrixf(projection.get(FloatArray(16)))
                            glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                            glClearColor(.7f,.77f,.77f,1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                            light.begin(1f,RenderQuality.HIGH,eye)
                            terrain.draw(eye,.1f); stream.draw(eye,.1f); light.end()
                            if (frame>=0) {
                                val point=CityPoint(x,z)
                                sim.update((wall*1e9).toLong(),wall,.125f,emptyList(),listOf(point))
                                val states=sim.snapshots(point)
                                people.applyCivilians(states.filter { it.type==WorldRules.TOWN_RESIDENT_TYPE })
                                people.applyGuards(CityRoutes.guards.mapIndexed { i,r ->
                                    val (p,yaw)=r.sample(wall)
                                    EntitySnapshot(2300L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,
                                        WorldRules.CITY_GUARD_TYPE,0,3)
                                },wall)
                                people.update(wall); animals.applySnapshot(states); animals.update(.125f); traffic.apply(states)
                                val loaded: (Float,Float)->Boolean = { a,b -> stream.isLoaded(a,b) && terrain.isLoaded(a,b) }
                                people.draw(frame.toFloat(),true,vp,eye,loaded)
                                animals.draw(vp,eye,loaded); traffic.draw(eye,vp,loaded)
                                glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                                val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                                for (py in 0 until h) for (px in 0 until w) {
                                    val i=(py*w+px)*4
                                    image.setRGB(px,h-1-py,((pixels.get(i).toInt() and 255) shl 16) or
                                        ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                                }
                                video.frame(image)
                                wall+=.125
                            } else {
                                sim.update((wall*1e9).toLong(),wall,0f,emptyList(),listOf(CityPoint(x,z)))
                                Thread.sleep(10)
                            }
                        }
                    }
                } finally { MemoryUtil.memFree(pixels); CityCrowdModels.dispose() }
            } } }
        } finally {
            GlbModels.dispose(); ObjModels.dispose()
            glfwDestroyWindow(window); GL.setCapabilities(null); glfwTerminate()
        }
    }

    @Test fun record() {
        val market=CityPlaces.all.first { it.kind==CityPlaces.Kind.FISH }.door
        data class Crossing(val a: CityPoint,val b: CityPoint,val t: Float)
        val crossing=CityStreets.streets.asSequence().flatMap { it.points.zipWithNext().asSequence() }
            .flatMap { (a,b) ->
                val dx=b.x-a.x; val dz=b.z-a.z
                val ts=buildList {
                    if (abs(dx)>1f) for (k in floor(minOf(a.x,b.x)/64).toInt()..ceil(maxOf(a.x,b.x)/64).toInt())
                        add((k*64f-a.x)/dx)
                    if (abs(dz)>1f) for (k in floor(minOf(a.z,b.z)/64).toInt()..ceil(maxOf(a.z,b.z)/64).toInt())
                        add((k*64f-a.z)/dz)
                }
                ts.asSequence().filter { it in .25f.. .75f && hypot(dx,dz)>25f }
                    .map { Crossing(a,b,it) }
            }.minByOrNull {
                hypot(it.a.x+(it.b.x-it.a.x)*it.t-market.x,it.a.z+(it.b.z-it.a.z)*it.t-market.z)
            } ?: error("No crossing")
        val dx=crossing.b.x-crossing.a.x; val dz=crossing.b.z-crossing.a.z
        val len=hypot(dx,dz)
        val cx=crossing.a.x+dx*crossing.t; val cz=crossing.a.z+dz*crossing.t
        val dir=File("build/reports/city-acceptance").apply { mkdirs() }
        check(glfwInit()); glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val w=960; val h=540; val window=glfwCreateWindow(w,h,"city boundary",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            CityLighting().use { light -> CityLandscape().use { terrain -> CityStream("city-full").use { stream ->
                val residents=CityResidents(forceDay=false)
                val actors=Residents().apply { cityWorld=true }
                val animals=Cats()
                val traffic=CityCarriageRenderer()
                val projection=Matrix4f().perspective(1.134f,w.toFloat()/h,.1f,400f)
                val pixels=MemoryUtil.memAlloc(w*h*4)
                glViewport(0,0,w,h)
                glEnable(GL_DEPTH_TEST)
                try {
                    CityMjpeg(File(dir,"chunk-crossing.avi"),w,h,8).use { video ->
                        for (frame in -30 until 48) {
                            val d=if (frame<0) -12f else -12f+24f*frame/47f
                            val x=cx+dx/len*d; val z=cz+dz/len*d
                            val eye=Vector3f(x,CityTerrain.walkingHeight(x,z)+2.3f,z)
                            val target=Vector3f(x+dx/len*8,eye.y-.6f,z+dz/len*8)
                            val view=Matrix4f().lookAt(eye,target,Vector3f(0f,1f,0f))
                            val vp=Matrix4f(projection).mul(view)
                            glMatrixMode(GL_PROJECTION); glLoadMatrixf(projection.get(FloatArray(16)))
                            glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                            glClearColor(.7f,.77f,.77f,1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                            light.begin(1f,RenderQuality.HIGH,eye)
                            terrain.draw(eye,.1f); stream.draw(eye,.1f)
                            light.end()
                            if (frame<0) { Thread.sleep(10); continue }
                            val time=780.0+frame*.125
                            val point=CityPoint(x,z)
                            residents.update(frame*125_000_000L,time,.125f,emptyList(),listOf(point))
                            val states=residents.snapshots(point)
                            actors.applyCivilians(states.filter { it.type==WorldRules.TOWN_RESIDENT_TYPE })
                            actors.applyGuards(CityRoutes.guards.mapIndexed { i,r ->
                                val (p,yaw)=r.sample(time)
                                EntitySnapshot(2300L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,
                                    WorldRules.CITY_GUARD_TYPE,0,3)
                            },time)
                            actors.update(time); animals.applySnapshot(states); animals.update(.125f); traffic.apply(states)
                            val loaded: (Float,Float)->Boolean = { a,b -> stream.isLoaded(a,b) && terrain.isLoaded(a,b) }
                            actors.draw(frame.toFloat(),true,vp,eye,loaded)
                            animals.draw(vp,eye,loaded); traffic.draw(eye,vp,loaded)
                            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                            val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                            for (py in 0 until h) for (px in 0 until w) {
                                val i=(py*w+px)*4
                                image.setRGB(px,h-1-py,((pixels.get(i).toInt() and 255) shl 16) or
                                    ((pixels.get(i+1).toInt() and 255) shl 8) or (pixels.get(i+2).toInt() and 255))
                            }
                            video.frame(image)
                        }
                    }
                } finally { MemoryUtil.memFree(pixels); CityCrowdModels.dispose() }
            } } }
        } finally {
            GlbModels.dispose(); ObjModels.dispose()
            glfwDestroyWindow(window); GL.setCapabilities(null); glfwTerminate()
        }
    }
}

private class CityMjpeg(file: File,private val width: Int,private val height: Int,private val fps: Int): AutoCloseable {
    private val out=RandomAccessFile(file,"rw")
    private val index=mutableListOf<Pair<Int,Int>>()
    private fun tag(s: String) { out.writeBytes(s) }
    private fun u16(v: Int) { out.write(v and 255); out.write(v ushr 8 and 255) }
    private fun u32(v: Int) { u16(v); u16(v ushr 16) }
    private fun patch(at: Long,v: Int) { val p=out.filePointer; out.seek(at); u32(v); out.seek(p) }
    private val riffSize: Long
    private val hdrlSize: Long
    private val strlSize: Long
    private val totalFrames: Long
    private val streamFrames: Long
    private val moviSize: Long
    private val moviStart: Long
    init {
        out.setLength(0)
        tag("RIFF"); riffSize=out.filePointer; u32(0); tag("AVI ")
        tag("LIST"); hdrlSize=out.filePointer; u32(0); tag("hdrl")
        tag("avih"); u32(56); u32(1_000_000/fps); u32(width*height*3*fps); u32(0); u32(0x10)
        totalFrames=out.filePointer; u32(0); u32(0); u32(1); u32(width*height*3)
        u32(width); u32(height); repeat(4) { u32(0) }
        tag("LIST"); strlSize=out.filePointer; u32(0); tag("strl")
        tag("strh"); u32(56); tag("vids"); tag("MJPG"); u32(0); u16(0); u16(0)
        u32(0); u32(1); u32(fps); u32(0); streamFrames=out.filePointer; u32(0)
        u32(width*height*3); u32(-1); u32(0); u16(0); u16(0); u16(width); u16(height)
        tag("strf"); u32(40); u32(40); u32(width); u32(height); u16(1); u16(24)
        tag("MJPG"); u32(width*height*3); u32(0); u32(0); u32(0); u32(0)
        patch(strlSize,(out.filePointer-strlSize-4).toInt())
        patch(hdrlSize,(out.filePointer-hdrlSize-4).toInt())
        tag("LIST"); moviSize=out.filePointer; u32(0); moviStart=out.filePointer; tag("movi")
    }
    fun frame(image: BufferedImage) {
        val bytes=ByteArrayOutputStream().use { buf -> ImageIO.write(image,"jpg",buf); buf.toByteArray() }
        index.add((out.filePointer-moviStart).toInt() to bytes.size)
        tag("00dc"); u32(bytes.size); out.write(bytes); if (bytes.size%2!=0) out.write(0)
    }
    override fun close() {
        patch(moviSize,(out.filePointer-moviSize-4).toInt())
        tag("idx1"); u32(index.size*16)
        for ((offset,size) in index) { tag("00dc"); u32(0x10); u32(offset); u32(size) }
        patch(riffSize,(out.length()-8).toInt()); patch(totalFrames,index.size); patch(streamFrames,index.size)
        out.close()
    }
}
