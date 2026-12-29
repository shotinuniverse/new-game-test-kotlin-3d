package game.shared

import kotlin.math.*

/** Deterministic civilian simulation shared by the server and local city preview. */
class CityResidents {
    private class Resident {
        val walker = CityWalker()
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
        var alarm = 0
    }
    private val people = List(CityRoutes.civilians.size) { Resident() }

    fun shot(at: ShotPoint, now: Long) {
        people.filter { it.initialized && hypot(it.x-at.x,it.z-at.z) < 12f }.forEach {
            it.threatX = at.x; it.threatZ = at.z; it.until = now+5_000_000_000L
            it.returning = true; it.alarm = 2
        }
    }

    fun update(now: Long, seconds: Double, dt: Float, armed: List<ShotPoint>) {
        people.forEachIndexed { i, p ->
            val (goal,heading) = CityRoutes.civilians[i].sample(seconds)
            if (!p.initialized) {
                p.x = goal.x; p.z = goal.z; p.yaw = heading; p.initialized = true
            }
            val threat = armed.filter { hypot(p.x-it.x,p.z-it.z) < 8f }
                .minByOrNull { hypot(p.x-it.x,p.z-it.z) }
            if (threat != null) {
                if (now >= p.until) p.alarm = 1
                p.threatX = threat.x; p.threatZ = threat.z
                p.until = maxOf(p.until,now+3_000_000_000L)
                p.returning = true
            }
            p.fleeing = now < p.until
            val oldX = p.x; val oldZ = p.z
            if (p.fleeing) {
                val dx = p.x-p.threatX; val dz = p.z-p.threatZ
                val length = hypot(dx,dz)
                val angle = if (length > .001f) atan2(dx,dz) else i*1.1f
                if (length < 12f && dt > 0f) {
                    val step = dt*3.5f
                    val next = listOf(0f,.55f,-.55f,1.1f,-1.1f,1.57f,-1.57f).asSequence()
                        .map { CityPoint(p.x+sin(angle+it)*step,p.z+cos(angle+it)*step) }
                        .firstOrNull { CityRoutes.clearLine(CityPoint(p.x,p.z),it) }
                    if (next != null) { p.x = next.x; p.z = next.z }
                }
            } else if (p.returning) {
                val (x,z) = p.walker.step(p.x,p.z,goal.x,goal.z,dt*2.5f)
                p.x = x; p.z = z
                if (hypot(goal.x-x,goal.z-z) < .1f) { p.returning = false; p.walker.reset() }
            } else {
                p.x = goal.x; p.z = goal.z; p.yaw = heading; p.alarm = 0
            }
            p.walking = hypot(p.x-oldX,p.z-oldZ) > .0001f
            if (p.walking && (p.fleeing || p.returning)) p.yaw = atan2(p.x-oldX,p.z-oldZ)
        }
    }

    fun snapshots() = people.mapIndexedNotNull { i,p -> if (!p.initialized) null else EntitySnapshot(
        2200L+i,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,p.yaw,WorldRules.TOWN_RESIDENT_TYPE,
        if (p.walking) 1 else 0,p.alarm,windup = p.fleeing,
    ) }
}
