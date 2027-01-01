package game.client

import game.shared.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL33.*
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Locale
import java.util.concurrent.locks.LockSupport
import kotlin.math.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Opt-in real-time renderer exercise. Run without parallel GPU tests. */
@EnabledIfEnvironmentVariable(named = "CITY_SOAK", matches = "1")
class CitySoakTest {
    private val route = listOf(
        0f to 0f, -240f to -215f, -500f to 150f, -200f to 500f,
        350f to 350f, 920f to -90f, 500f to -200f
    )
    private fun routeAt(t: Double): Pair<Float, Float> {
        val u = ((t % 240.0) / 240.0 * route.size).toFloat()
        val i = floor(u).toInt().coerceIn(0, route.lastIndex)
        val f = u-i
        fun coord(get: (Pair<Float,Float>) -> Float): Float {
            fun p(n: Int) = get(route[(i+n+route.size)%route.size])
            val a=p(-1); val b=p(0); val c=p(1); val d=p(2)
            return .5f*((2*b)+(-a+c)*f+(2*a-5*b+4*c-d)*f*f+(-a+3*b-3*c+d)*f*f*f)
        }
        return coord { it.first } to coord { it.second }
    }

    @Test fun cityRouteAndResourceLifetime() {
        val seconds = (System.getenv("CITY_SOAK_SECONDS")?.toIntOrNull() ?: 1200).coerceAtLeast(5)
        val width = System.getenv("CITY_SOAK_WIDTH")?.toIntOrNull() ?: 1280
        val height = System.getenv("CITY_SOAK_HEIGHT")?.toIntOrNull() ?: 720
        val liveProfile=System.getenv("CITY_SOAK_LOCAL")=="1"
        val dir = File(if (liveProfile) "build/reports/city-soak-live" else "build/reports/city-soak").apply { mkdirs() }
        val marker = File(dir,"render.pid")
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE)
        val window=glfwCreateWindow(width,height,"city soak",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        val scene=ScenePass()
        val lighting=CityLighting()
        var landscape=CityLandscape()
        var stream=CityStream("city-full")
        var legacy: TerrainChunks? = null
        val sites=CitySiteRenderer()
        // Exercise the full schedule even while the game is configured to force daytime.
        val people=CityResidents(forceDay=false)
        val actors=Residents().apply { cityWorld=true }
        val animals=Cats()
        val traffic=CityCarriageRenderer()
        val live=if (liveProfile) LocalCitySimulation() else null
        val market=if (liveProfile) CityPlaces.all.first { it.kind==CityPlaces.Kind.FISH }.door else null
        fun routePosition(t: Double): Pair<Float,Float> = if (market==null) routeAt(t) else
            (market.x+sin(t*.2).toFloat()*12f) to (market.z+cos(t*.2).toFloat()*12f)
        var lastSimulation=0.0
        var lastTickMs=0.0
        var states=emptyList<EntitySnapshot>()
        val populationLog=File(dir,"population.csv").bufferedWriter()
        populationLog.write("seconds,simulation_ms,active_residents,drawn_residents,near_entities,snapshot_bytes\n")
        val cpu=ManagementFactory.getThreadMXBean()
        val heap=ManagementFactory.getMemoryMXBean()
        val buffers=ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean::class.java)
        val gc=ManagementFactory.getGarbageCollectorMXBeans()
        val previous=RenderQuality.current
        val profileGpu=System.getenv("CITY_SOAK_UNCAPPED")=="1"
        val query=if(profileGpu) glGenQueries() else 0
        val projection=Matrix4f().perspective(1.134f,width.toFloat()/height,.1f,400f)
        val frameTimes=ArrayList<Double>()
        val cpuTimes=ArrayList<Double>()
        val gpuTimes=ArrayList<Double>()
        var maxLoaded=0
        var maxDetailed=0
        var maxHeap=0L
        var count=0L
        val start=System.nanoTime()
        val slow=File(dir,"slow-frames.csv").bufferedWriter()
        slow.write("seconds,phase,x,z,frame_ms,render_ms,wait_ms,cpu_ms,begin_ms,terrain_ms,stream_ms,sites_ms,actors_ms,finish_ms\n")
        var last=start
        var sample=start
        var lastLog=start
        var phase="cold"
        val tail=if(seconds>=1200) 75.0 else 12.0
        fun elapsed()=(System.nanoTime()-start)/1e9
        fun fmt(x: Double)=String.format(Locale.ROOT,"%.3f",x)
        fun percentile(values: List<Double>, p: Double): Double {
            if(values.isEmpty()) return 0.0
            val sorted=values.sorted()
            return sorted[((sorted.size-1)*p).toInt()]
        }
        try {
            Ui.init()
            RenderQuality.current=RenderQuality.HIGH
            println("City soak GPU="+glGetString(GL_RENDERER)+" resolution="+width+"x"+height+" routeSeconds="+seconds)
            marker.writeText(ProcessHandle.current().pid().toString())
            File(dir,"frames.csv").bufferedWriter().use { csv ->
                csv.write("seconds,phase,frames,mean_ms,p50_ms,p95_ms,p99_ms,max_ms,cpu_mean_ms,gpu_mean_ms,heap_bytes,direct_bytes,gc_count,gc_ms,loaded,details,failed\n")
                while(elapsed()<seconds+tail) {
                    val now=System.nanoTime()
                    val t=elapsed()
                    val nextPhase=when {
                        t<1 -> "cold"
                        t<seconds -> "circle"
                        t<seconds+tail*.27 -> "rapid"
                        t<seconds+tail*.53 -> "idle"
                        t<seconds+tail*.70 -> "legacy"
                        else -> "return"
                    }
                    if(nextPhase!=phase) {
                        phase=nextPhase
                        if(phase=="legacy") {
                            stream.close(); landscape.close()
                            legacy=TerrainChunks()
                        }
                        if(phase=="return") {
                            legacy?.dispose(); legacy=null
                            stream=CityStream("city-full"); landscape=CityLandscape()
                        }
                        println("City soak phase="+phase+" seconds="+fmt(t))
                    }
                    RenderQuality.current=if(phase=="rapid") RenderQuality.LOW else RenderQuality.HIGH
                    val pos=when(phase) {
                        "rapid" -> route[(t*3).toInt()%route.size]
                        "idle" -> 0f to 0f
                        "legacy" -> 0f to -4f
                        else -> routePosition(t)
                    }
                    val eye=Vector3f(pos.first,if(phase=="legacy") 2.15f else if (liveProfile)
                        CityTerrain.walkingHeight(pos.first,pos.second)+2.3f else 18f+4f*sin(t*.1).toFloat(),pos.second)
                    val ahead=routePosition(t+.5)
                    val target=if(phase=="legacy") Vector3f(0f,1.25f,0f)
                        else if(phase=="rapid" || phase=="idle") Vector3f(eye.x+5,5f,eye.z+10)
                        else if (market!=null) Vector3f(market.x,CityTerrain.walkingHeight(market.x,market.z)+1.5f,market.z)
                        else Vector3f(ahead.first,4f,ahead.second)
                    val view=Matrix4f().lookAt(eye,target,Vector3f(0f,1f,0f))
                    val dt=((now-last)/1e9).toFloat().coerceIn(.001f,.1f)
                    val cpuStart=if(cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else 0L
                    if(query!=0) glBeginQuery(GL_TIME_ELAPSED,query)
                    glMatrixMode(GL_PROJECTION); glLoadMatrixf(projection.get(FloatArray(16)))
                    glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
                    val sky=defaultSkyState()
                    scene.begin(width,height,sky.daylight,0f,RenderQuality.current.sceneScale)
                    val afterBegin=System.nanoTime()
                    var afterTerrain=afterBegin
                    var afterStream=afterBegin
                    var afterSites=afterBegin
                    var afterActors=afterBegin
                    glClearColor(.70f,.77f,.77f,1f)
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    glEnable(GL_DEPTH_TEST)
                    if(phase=="legacy") {
                        val old=checkNotNull(legacy)
                        old.draw(eye,t.toFloat(),Matrix4f(projection).mul(view),sky=sky)
                        old.drawWater(t.toFloat(),eye,sky,defaultWeatherState())
                        afterTerrain=System.nanoTime()
                        afterStream=afterTerrain; afterSites=afterTerrain; afterActors=afterTerrain
                    } else {
                        lighting.begin(sky.daylight,RenderQuality.current)
                        landscape.draw(eye,dt)
                        afterTerrain=System.nanoTime()
                        stream.draw(eye,dt,RenderQuality.current)
                        afterStream=System.nanoTime()
                        lighting.end()
                        sites.draw(eye)
                        afterSites=System.nanoTime()
                        live?.setObserver(eye.x,eye.z,emptyList())
                        if (live!=null && live.snapshots!==states) {
                            states=live.snapshots
                            actors.applyCivilians(states.filter { it.type==WorldRules.TOWN_RESIDENT_TYPE })
                            actors.applyGuards(CityRoutes.guards.mapIndexed { i, route ->
                                val (p,yaw)=route.sample(System.currentTimeMillis()/1000.0)
                                EntitySnapshot(2300L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,
                                    WorldRules.CITY_GUARD_TYPE,0,3)
                            })
                            animals.applySnapshot(states); traffic.apply(states)
                        } else if (live==null && (t-lastSimulation>=.1 || states.isEmpty())) {
                            val tickStart=System.nanoTime()
                            val wall=t
                            people.update(now,wall,(t-lastSimulation).toFloat().coerceIn(0f,.2f),
                                emptyList(),listOf(CityPoint(eye.x,eye.z)))
                            states=people.snapshots(CityPoint(eye.x,eye.z))
                            actors.applyCivilians(states.filter { it.type==WorldRules.TOWN_RESIDENT_TYPE })
                            actors.applyGuards(CityRoutes.guards.mapIndexed { i, route ->
                                val (p,yaw)=route.sample(wall)
                                EntitySnapshot(2300L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,
                                    WorldRules.CITY_GUARD_TYPE,0,3)
                            },wall)
                            animals.applySnapshot(states)
                            traffic.apply(states)
                            lastTickMs=(System.nanoTime()-tickStart)/1e6
                            lastSimulation=t
                        }
                        actors.update(if (liveProfile) System.currentTimeMillis()/1000.0 else t)
                        animals.update(dt)
                        val loaded: (Float,Float)->Boolean = { x,z -> stream.isLoaded(x,z) && landscape.isLoaded(x,z) }
                        val vp=Matrix4f(projection).mul(view)
                        actors.draw(t.toFloat(),true,vp,eye,loaded)
                        animals.draw(vp,eye,loaded)
                        traffic.draw(eye,vp,loaded)
                        afterActors=System.nanoTime()
                    }
                    scene.finish()
                    if(query!=0) {
                        glEndQuery(GL_TIME_ELAPSED)
                        gpuTimes.add(glGetQueryObjectui64(query,GL_QUERY_RESULT)/1e6)
                    }
                    val cpuEnd=if(cpu.isCurrentThreadCpuTimeSupported) cpu.currentThreadCpuTime else 0L
                    cpuTimes.add((cpuEnd-cpuStart)/1e6)
                    val renderEnd=System.nanoTime()
                    // Cap the exercise at 60 Hz without a busy spin.
                    val wait=16_666_667L-(renderEnd-now)
                    if(!profileGpu && wait>0) LockSupport.parkNanos(wait)
                    val end=System.nanoTime()
                    val frameMs=(end-last)/1e6
                    frameTimes.add(frameMs)
                    if(frameMs>50.0) {
                        slow.write(listOf(fmt(t),phase,fmt(eye.x.toDouble()),fmt(eye.z.toDouble()),
                            fmt(frameMs),fmt((renderEnd-now)/1e6),fmt((end-renderEnd)/1e6),
                            fmt((cpuEnd-cpuStart)/1e6),fmt((afterBegin-now)/1e6),
                            fmt((afterTerrain-afterBegin)/1e6),fmt((afterStream-afterTerrain)/1e6),
                            fmt((afterSites-afterStream)/1e6),fmt((afterActors-afterSites)/1e6),
                            fmt((renderEnd-afterActors)/1e6)).joinToString(",")+"\n")
                        slow.flush()
                    }
                    last=end
                    count++
                    maxLoaded=max(maxLoaded,stream.loadedCount())
                    maxDetailed=max(maxDetailed,stream.detailedCount())
                    assertEquals(0,stream.failed)
                    assertTrue(stream.loadedCount()<=96)
                    if(end-sample>=1_000_000_000L) {
                        val used=heap.heapMemoryUsage.used
                        maxHeap=max(maxHeap,used)
                        val direct=buffers.filter { it.name=="direct" }.sumOf { it.memoryUsed.coerceAtLeast(0) }
                        val bytes=GameProtocol.encodeSnapshot(WorldSnapshot(1L,
                            listOf(PlayerSnapshot(1L,eye.x,eye.y,eye.z,0f)),entities=states)).toByteArray().size
                        populationLog.write(listOf(fmt(t),if (liveProfile) "-1" else fmt(lastTickMs),
                            if (liveProfile) -1 else people.activeCount(),
                            actors.lastDrawn,states.size,bytes).joinToString(",")+"\n")
                        populationLog.flush()
                        csv.write(listOf(fmt(t),phase,frameTimes.size,fmt(frameTimes.average()),
                            fmt(percentile(frameTimes,.5)),fmt(percentile(frameTimes,.95)),
                            fmt(percentile(frameTimes,.99)),fmt(frameTimes.maxOrNull()?:0.0),
                            fmt(cpuTimes.average()),fmt(gpuTimes.average().takeIf { it.isFinite() } ?: 0.0),used,direct,gc.sumOf { it.collectionCount.coerceAtLeast(0) },
                            gc.sumOf { it.collectionTime.coerceAtLeast(0) },stream.loadedCount(),
                            stream.detailedCount(),stream.failed).joinToString(",")+"\n")
                        csv.flush()
                        frameTimes.clear(); cpuTimes.clear(); gpuTimes.clear(); sample=end
                    }
                    if(end-lastLog>=60_000_000_000L) {
                        println("City soak seconds="+fmt(t)+" chunks="+stream.loadedCount()+" max="+maxLoaded)
                        lastLog=end
                    }
                }
            }
            check(glGetError()==GL_NO_ERROR)
            println("City soak completed frames="+count+" maxLoaded="+maxLoaded+" maxDetailed="+maxDetailed+" maxHeap="+maxHeap)
        } finally {
            slow.close()
            populationLog.close()
            live?.close()
            marker.delete()
            if(query!=0) glDeleteQueries(query)
            legacy?.dispose()
            stream.close(); landscape.close(); lighting.close()
            scene.dispose(); CityCrowdModels.dispose(); Materials.dispose(); GlbModels.dispose(); ObjModels.dispose(); Ui.dispose()
            RenderQuality.current=previous
            glfwDestroyWindow(window); GL.setCapabilities(null); glfwTerminate()
        }
    }
}
