package game.client

import game.shared.CityPoint
import game.shared.CityResidents
import game.shared.EntitySnapshot
import game.shared.ShotPoint
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Runs the local population independently of the render loop. */
internal class LocalCitySimulation : AutoCloseable {
    private data class Input(val observer: CityPoint, val armed: List<ShotPoint>)
    @Volatile private var input: Input? = null
    @Volatile var snapshots: List<EntitySnapshot> = emptyList()
        private set
    @Volatile var overview: List<game.shared.CityMapActor> = emptyList()
        private set
    @Volatile var overviewEnabled=false
    private var lastOverview=0L
    @Volatile private var closed = false
    private val executor=Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task,"local-city").apply { isDaemon=true }
    }
    private var residents: CityResidents? = null
    private var previous = 0L

    init {
        executor.scheduleWithFixedDelay({
            val current=input
            if (!closed && current!=null) {
                try {
                    val sim=residents ?: CityResidents().also { residents=it }
                    val now=System.nanoTime()
                    val dt=if (previous==0L) 0f else ((now-previous)/1_000_000_000f).coerceIn(0f,.2f)
                    previous=now
                    sim.update(now,System.currentTimeMillis()/1000.0,dt,current.armed,listOf(current.observer))
                    if (!closed) snapshots=sim.snapshots(current.observer)
                    if (overviewEnabled && now-lastOverview>=1_000_000_000L) {
                        overview=sim.snapshots().filter { it.type==game.shared.WorldRules.TOWN_RESIDENT_TYPE }
                            .map(game.shared.CityMapActor::from) + game.shared.CityRoutes.guards.mapIndexed { i,r ->
                                val (p,_)=r.sample(System.currentTimeMillis()/1000.0)
                                game.shared.CityMapActor(2300L+i,p.x,p.z,game.shared.WorldRules.CITY_GUARD_TYPE)
                            }
                        lastOverview=now
                    }
                } catch (e: Exception) {
                    System.err.println("Local city simulation failed: ${e.message}")
                }
            }
        },0,100,TimeUnit.MILLISECONDS)
    }

    fun setObserver(x: Float,z: Float,armed: List<ShotPoint>) { input=Input(CityPoint(x,z),armed) }

    override fun close() {
        closed=true
        executor.shutdownNow()
    }
}
