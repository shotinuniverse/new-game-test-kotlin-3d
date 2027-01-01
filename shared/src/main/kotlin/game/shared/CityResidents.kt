package game.shared

import kotlin.math.*

/** Distances are measured from every player, independently of client cameras. */
object CityInterest {
    const val SNAPSHOT = 200f
    const val ACTIVATE = 240f
    const val RELEASE = 300f
    fun near(x: Float,z: Float,players: List<CityPoint>,radius: Float): Boolean =
        players.any { (x-it.x)*(x-it.x)+(z-it.z)*(z-it.z)<=radius*radius }
}

/** Authoritative civilian movement. World time selects goals, monotonic time controls alarms. */
class CityResidents(private val forceDay: Boolean = WorldTime.FORCE_DAY,
                    private val population: List<CityPopulation.Person> = CityPopulation.people) {
    private class Resident {
        val walker = CityWalker(128)
        var initialized = false
        var x = 0f
        var z = 0f
        var yaw = 0f
        var walking = false
        var hidden = false
        var hiddenAt: CityPoint? = null
        var fleeing = false
        var until = 0L
        var threatX = 0f
        var threatZ = 0f
        var alarm = 0
    }
    private val people = population.map { Resident() }
    private val traffic = CityCarriages.Traffic()
    private val animals = CityAnimals.Simulation()
    private var lastMillis = 0L
    fun activeCount() = people.count { it.initialized }

    private fun nearVehicle(x: Float,z: Float,vehicles: List<CityCarriages.VehiclePose>): Boolean =
        vehicles.any { v ->
            hypot(x-v.horse.x,z-v.horse.z)<1.45f || hypot(x-v.body.x,z-v.body.z)<1.65f
        }

    private class CrowdSpace {
        private val cells=HashMap<Long,MutableList<Resident>>()
        private fun cell(v: Float) = floor(v/2f).toInt()
        private fun key(x: Int,z: Int) = (x.toLong() shl 32) xor (z.toLong() and 0xffffffffL)
        fun add(p: Resident) {
            cells.getOrPut(key(cell(p.x),cell(p.z))) { mutableListOf() }.add(p)
        }
        fun remove(p: Resident) { cells[key(cell(p.x),cell(p.z))]?.remove(p) }
        fun free(x: Float,z: Float): Boolean {
            val cx=cell(x); val cz=cell(z)
            for (j in cz-1..cz+1) for (i in cx-1..cx+1) {
                val group=cells[key(i,j)] ?: continue
                for (p in group) if ((p.x-x)*(p.x-x)+(p.z-z)*(p.z-z)<.85f*.85f) return false
            }
            return true
        }
    }
    fun shot(at: ShotPoint, now: Long) {
        people.filter { it.initialized && !it.hidden && hypot(it.x-at.x,it.z-at.z)<12f }.forEach {
            it.threatX=at.x; it.threatZ=at.z; it.until=now+5_000_000_000L; it.alarm=2
        }
    }

    fun update(now: Long, seconds: Double, dt: Float, armed: List<ShotPoint>,
               players: List<CityPoint>? = null) {
        traffic.update(dt,players.orEmpty())
        val vehicles=traffic.snapshots().mapNotNull { it.vehicle }
        animals.update(seconds,dt,vehicles,players)
        val millis = (seconds*1000.0).toLong()
        lastMillis=millis
        val space=CrowdSpace()
        for (p in people) if (p.initialized && !p.hidden) space.add(p)
        people.forEachIndexed { i,p ->
            if (p.initialized && !p.hidden) space.remove(p)
            try {
            val goal = CityPopulation.goal(population[i],millis,forceDay)
            if (players!=null && now>=p.until &&
                !CityInterest.near(goal.point.x,goal.point.z,players,CityInterest.ACTIVATE) &&
                (!p.initialized || !CityInterest.near(p.x,p.z,players,CityInterest.RELEASE))) {
                p.initialized=false
                p.hidden=false
                p.hiddenAt=null
                p.walking=false
                p.fleeing=false
                p.alarm=0
                p.walker.reset()
                return@forEachIndexed
            }
            if (!p.initialized) {
                p.x=goal.point.x; p.z=goal.point.z; p.initialized=true; p.hidden=goal.indoors
                if (p.hidden) p.hiddenAt=goal.point
                if (!p.hidden && !space.free(p.x,p.z)) {
                    val startX=p.x; val startZ=p.z
                    search@ for (ring in 1..16) for (n in 0 until 24) {
                        val a=(n+i%24)*PI.toFloat()/12
                        val x=startX+cos(a)*ring*.9f; val z=startZ+sin(a)*ring*.9f
                        if (space.free(x,z) && CityRoutes.clearLine(CityPoint(startX,startZ),CityPoint(x,z))) {
                            p.x=x; p.z=z; break@search
                        }
                    }
                }
            }
            if (p.hidden && goal.indoors && p.hiddenAt==goal.point) {
                p.walking=false
                return@forEachIndexed
            }
            val threat = if (p.hidden) null else armed.minByOrNull { hypot(p.x-it.x,p.z-it.z) }
                ?.takeIf { hypot(p.x-it.x,p.z-it.z)<8f }
            if (threat!=null) {
                if (now>=p.until) p.alarm=1
                p.threatX=threat.x; p.threatZ=threat.z; p.until=maxOf(p.until,now+3_000_000_000L)
            }
            p.fleeing=now<p.until
            val oldX=p.x; val oldZ=p.z
            val vehicle=vehicles.minByOrNull { hypot(it.horse.x-p.x,it.horse.z-p.z) }
                ?.takeIf { nearVehicle(p.x,p.z,listOf(it)) }
            if (vehicle!=null && !p.hidden && dt>0f) {
                val angle=atan2(p.x-vehicle.body.x,p.z-vehicle.body.z)
                val step=dt.coerceAtMost(.2f)*2.4f
                val next=listOf(0f,.6f,-.6f,1.2f,-1.2f).asSequence().map {
                    CityPoint(p.x+sin(angle+it)*step,p.z+cos(angle+it)*step)
                }.firstOrNull { space.free(it.x,it.z) && CityRoutes.clearLine(CityPoint(p.x,p.z),it) }
                if (next!=null) { p.x=next.x; p.z=next.z }
                p.walker.reset()
            } else if (p.fleeing && !p.hidden) {
                val dx=p.x-p.threatX; val dz=p.z-p.threatZ
                val length=hypot(dx,dz)
                val angle=if (length>.001f) atan2(dx,dz) else i*1.1f
                if (length<12f && dt>0f) {
                    val step=dt*3.5f
                    val next=listOf(0f,.55f,-.55f,1.1f,-1.1f,1.57f,-1.57f).asSequence()
                        .map { CityPoint(p.x+sin(angle+it)*step,p.z+cos(angle+it)*step) }
                        .firstOrNull { space.free(it.x,it.z) && CityRoutes.clearLine(CityPoint(p.x,p.z),it) }
                    if (next!=null) { p.x=next.x; p.z=next.z }
                }
                p.walker.reset()
            } else {
                if (p.hidden) {
                    if (!space.free(p.x,p.z)) return@forEachIndexed
                    p.hidden=false; p.hiddenAt=null
                }
                if (hypot(goal.point.x-p.x,goal.point.z-p.z)<if (goal.indoors) .65f else .08f) {
                    p.hidden=goal.indoors
                    p.hiddenAt=if (p.hidden) goal.point else null
                    p.walking=false
                    p.alarm=0
                    goal.lookAt?.let {
                        if (hypot(it.x-p.x,it.z-p.z)>.01f) p.yaw=atan2(it.x-p.x,it.z-p.z)
                    }
                    return@forEachIndexed
                }
                val (x,z)=p.walker.step(p.x,p.z,goal.point.x,goal.point.z,dt.coerceIn(0f,10f)*1.45f)
                if (space.free(x,z)) { p.x=x; p.z=z }
                else if (hypot(x-p.x,z-p.z)>.001f) {
                    val step=hypot(x-p.x,z-p.z)
                    val heading=atan2(x-p.x,z-p.z)
                    for (turn in listOf(.8f,-.8f,1.57f,-1.57f)) {
                        val nx=p.x+sin(heading+turn)*step
                        val nz=p.z+cos(heading+turn)*step
                        if (space.free(nx,nz) && CityRoutes.clearLine(CityPoint(p.x,p.z),CityPoint(nx,nz))) {
                            p.x=nx; p.z=nz; break
                        }
                    }
                }
                if (hypot(goal.point.x-p.x,goal.point.z-p.z)<.08f) {
                    p.hidden=goal.indoors
                    p.hiddenAt=if (p.hidden) goal.point else null
                    if (p.hidden) p.walker.reset()
                }
                p.alarm=0
            }
            p.walking=hypot(p.x-oldX,p.z-oldZ)>.0001f
            if (p.walking) p.yaw=atan2(p.x-oldX,p.z-oldZ)
            } finally {
                if (p.initialized && !p.hidden) space.add(p)
            }
        }
    }

    fun snapshots(observer: CityPoint? = null): List<EntitySnapshot> = people.mapIndexedNotNull { i,p ->
        if (!p.initialized) {
            if (observer!=null) null else {
                val goal=CityPopulation.goal(population[i],lastMillis,forceDay)
                if (goal.indoors) null else EntitySnapshot(population[i].id,goal.point.x,
                    CityTerrain.walkingHeight(goal.point.x,goal.point.z),goal.point.z,0f,
                    WorldRules.TOWN_RESIDENT_TYPE,1,0)
            }
        } else if (p.hidden || (observer!=null &&
            (p.x-observer.x)*(p.x-observer.x)+(p.z-observer.z)*(p.z-observer.z)>CityInterest.SNAPSHOT*CityInterest.SNAPSHOT)) null else EntitySnapshot(
            population[i].id,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,p.yaw,
            WorldRules.TOWN_RESIDENT_TYPE,if (p.walking) 1 else 0,p.alarm,windup=p.fleeing)
    } + animals.snapshots().filter {
        observer==null || (it.x-observer.x)*(it.x-observer.x)+(it.z-observer.z)*(it.z-observer.z)<=CityInterest.SNAPSHOT*CityInterest.SNAPSHOT
    } + traffic.snapshots(observer)
}
