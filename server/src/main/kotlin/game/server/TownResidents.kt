package game.server

import game.shared.CreepNavigation
import game.shared.CityResidents
import game.shared.EntitySnapshot
import game.shared.ShotPoint
import game.shared.Terrain
import game.shared.WorldRules
import kotlin.math.*

/** Shared town population: simulation belongs to the world, not each observing client. */
internal class TownResidents(private val cityWorld: Boolean = false) {
    private data class Stop(val time: Int, val x: Float, val z: Float)
    private val route = listOf(Stop(0,7f,30f), Stop(4,7f,35f), Stop(9,0.8f,35f), Stop(17,0.8f,35f),
        Stop(23,0.8f,43f), Stop(27,0.8f,48f), Stop(31,0.8f,48f), Stop(39,4f,38f),
        Stop(43,9f,38f), Stop(48,9f,44f), Stop(54,9f,44f), Stop(61,9f,35f),
        Stop(63,7f,35f), Stop(67,7f,30f), Stop(72,7f,30f))
    private class Resident {
        val navigation = CreepNavigation()
        var initialized = false
        var x = 0f
        var z = 0f
        var yaw = 0f
        var walking = false
        var fleeing = false
        var returning = false
        var until = 0L
        var threatX = 0f
        var threatZ = 0f
        var alarm = 0 // 1: weapon, 2: shot
    }
    private val city = if (cityWorld) CityResidents() else null
    private var cityStarted = false
    private var cityElapsed = 0f
    private val people = List(6) { Resident() }

    fun shot(at: ShotPoint, now: Long) {
        city?.let { it.shot(at,now); return }
        people.filter { it.initialized && (it.x-at.x).let { dx -> dx*dx } + (it.z-at.z).let { dz -> dz*dz } < 144f }
            .forEach { it.threatX = at.x; it.threatZ = at.z; it.until = now + 5_000_000_000L; it.returning = true; it.alarm = 2 }
    }

    fun update(now: Long, seconds: Double, dt: Float, armed: List<ShotPoint>,
               players: List<game.shared.CityPoint>? = null) {
        if (cityWorld) {
            cityElapsed+=dt
            if (!cityStarted || cityElapsed>=.099f) {
                city!!.update(now,seconds,cityElapsed.coerceAtMost(.2f),armed,players)
                cityStarted=true
                cityElapsed=0f
            }
            return
        }
        people.forEachIndexed { i, p ->
            val side = if (i%2 == 0) -1f else 1f
            val t = ((seconds + i/2*24) % 72).toFloat().coerceIn(0f,71.99999f)
            val k = route.indexOfFirst { it.time > t }
            val a = route[k-1]; val b = route[k]
            val f = (t-a.time)/(b.time-a.time)
            val dx = side*(b.x-a.x); val dz = b.z-a.z
            val goalX = side*a.x+f*dx; val goalZ = a.z+f*dz
            if (!p.initialized) { p.x = goalX; p.z = goalZ; p.initialized = true }
            val threat = armed.filter { (p.x-it.x)*(p.x-it.x)+(p.z-it.z)*(p.z-it.z) < 64f }
                .minByOrNull { (p.x-it.x)*(p.x-it.x)+(p.z-it.z)*(p.z-it.z) }
            if (threat != null) {
                if (now >= p.until) p.alarm = 1
                p.threatX = threat.x; p.threatZ = threat.z
                p.until = maxOf(p.until,now+3_000_000_000L); p.returning = true
            }
            p.fleeing = now < p.until
            // Requests may ask the world for several snapshots within the same tick.
            // Preserve movement state when no simulation time has elapsed.
            if (dt <= 0f && p.returning) return@forEachIndexed
            if (p.fleeing) {
                val ax = p.x-p.threatX; val az = p.z-p.threatZ
                val length = hypot(ax,az)
                val heading = if (length > 0.001f) atan2(ax,az) else i*1.1f
                val step = dt*3.5f
                val destination = if (length < 12f && step > 0f)
                    listOf(0f,0.55f,-0.55f,1.1f,-1.1f,1.57f,-1.57f).map { angle ->
                        p.x+sin(heading+angle)*step to p.z+cos(heading+angle)*step
                    }.firstOrNull { (x,z) -> p.navigation.canReach(p.x,p.z,x,z) } else null
                p.walking = destination != null
                if (destination != null) {
                    p.yaw = atan2(destination.first-p.x,destination.second-p.z)
                    p.x = destination.first; p.z = destination.second
                }
            } else if (p.returning && hypot(goalX-p.x,goalZ-p.z) > 0.15f) {
                val (x,z) = p.navigation.step(p.x,p.z,goalX,goalZ,dt*2.5f)
                p.walking = hypot(x-p.x,z-p.z) > 0.0001f
                if (p.walking) p.yaw = atan2(x-p.x,z-p.z)
                p.x = x; p.z = z
            } else {
                p.returning = false
                p.alarm = if (a.time == 9 && t < 13f && side < 0f) 3
                    else if (a.time == 9 && t >= 13f && side > 0f) 4 else 0
                p.navigation.reset()
                p.x = goalX; p.z = goalZ; p.walking = dx != 0f || dz != 0f
                if (p.walking) p.yaw = atan2(dx,dz)
                else p.yaw = if (a.time == 9) (-90f*side)*(PI.toFloat()/180f) else 0f
            }
        }
    }

    // Resident entities use hp for the movement flag and maxHp for the alarm kind.
    fun snapshots(observer: game.shared.CityPoint? = null): List<EntitySnapshot> = city?.snapshots(observer) ?: people.mapIndexed { i, p ->
        EntitySnapshot(
        2200L+i, p.x,Terrain.walkingHeight(p.x,p.z),p.z,p.yaw,WorldRules.TOWN_RESIDENT_TYPE,
        if (p.walking) 1 else 0,p.alarm,windup = p.fleeing,
    ) }
}
