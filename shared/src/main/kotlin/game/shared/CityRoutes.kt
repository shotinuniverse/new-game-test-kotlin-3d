package game.shared

import java.util.PriorityQueue
import kotlin.math.*

/** Shared walkable routes. Coordinates are in metres, and IDs survive chunk changes. */
object CityRoutes {
    private data class Cell(val x: Int, val z: Int) {
        fun point() = CityPoint(x * 4f,z * 4f)
    }
    private data class Node(val cell: Cell, val cost: Float, val score: Float)

    fun clearLine(a: CityPoint, b: CityPoint): Boolean {
        val steps = ceil(hypot(b.x-a.x,b.z-a.z)).toInt().coerceAtLeast(1)
        return (0..steps).all {
            val t = it.toFloat()/steps
            CityDecor.canStand(a.x+(b.x-a.x)*t,a.z+(b.z-a.z)*t)
        }
    }

    /** A* on a local grid, followed by line-of-sight simplification. */
    fun path(start: CityPoint, end: CityPoint, maxSearch: Int = 20000): List<CityPoint> {
        if (clearLine(start,end)) return listOf(start,end)
        fun heuristic(c: Cell) = hypot(c.x*4f-end.x,c.z*4f-end.z)
        val open = PriorityQueue(compareBy<Node> { it.score }.thenBy { it.cell.x }.thenBy { it.cell.z })
        val costs = mutableMapOf<Cell,Float>()
        val parents = mutableMapOf<Cell,Cell>()
        val sx = (start.x/4f).roundToInt()
        val sz = (start.z/4f).roundToInt()
        for (dx in -2..2) for (dz in -2..2) {
            val c = Cell(sx+dx,sz+dz)
            if (!clearLine(start,c.point())) continue
            val cost = hypot(c.x*4f-start.x,c.z*4f-start.z)
            costs[c] = cost
            open.add(Node(c,cost,cost+heuristic(c)))
        }
        val offsets = listOf(-1 to 0,1 to 0,0 to -1,0 to 1,-1 to -1,-1 to 1,1 to -1,1 to 1)
        repeat(maxSearch) {
            val node = open.poll() ?: return emptyList()
            if (node.cost != costs[node.cell]) return@repeat
            val c = node.cell
            if (heuristic(c) <= 12f && clearLine(c.point(),end)) {
                val raw = mutableListOf(end)
                var cursor: Cell? = c
                while (cursor != null) {
                    raw.add(cursor.point())
                    cursor = parents[cursor]
                }
                raw.add(start)
                raw.reverse()
                val result = mutableListOf(raw.first())
                var i = 0
                while (i < raw.lastIndex) {
                    var next = raw.lastIndex
                    while (next > i+1 && !clearLine(raw[i],raw[next])) next--
                    result.add(raw[next])
                    i = next
                }
                return result
            }
            for ((dx,dz) in offsets) {
                val n = Cell(c.x+dx,c.z+dz)
                val cost = node.cost + if (dx != 0 && dz != 0) 5.656854f else 4f
                if (cost >= (costs[n] ?: Float.MAX_VALUE) || !clearLine(c.point(),n.point())) continue
                costs[n] = cost
                parents[n] = c
                open.add(Node(n,cost,cost+heuristic(n)))
            }
        }
        return emptyList()
    }

    data class Route(val points: List<CityPoint>, val speed: Float = 1.3f,
        val phase: Double = 0.0, val relief: Int = -1) {
        private val lengths = points.zipWithNext { a,b -> hypot(b.x-a.x,b.z-a.z) }
        val distance = lengths.sum()
        /** Out and back, with a pause at both ends. */
        fun sample(seconds: Double): Pair<CityPoint,Float> {
            require(points.isNotEmpty())
            if (distance <= 0f) return points.first() to 0f
            val travel = distance/speed
            val pause = 8f
            val period = 2f*(travel+pause)
            val cycle = if (relief >= 0) period*2f else period
            val clock = (((seconds+phase) % cycle + cycle) % cycle).toFloat()
            // A relief partner waits at the starting post until the patrol returns.
            if (relief >= 0 && (clock >= period) != (relief == 1))
                return points.first() to atan2(points[1].x-points[0].x,points[1].z-points[0].z)
            val t = clock % period
            val reverse = t >= travel+pause
            val elapsed = if (reverse) t-travel-pause else t
            var d = (elapsed.coerceIn(0f,travel)*speed).coerceIn(0f,distance)
            if (reverse) d = distance-d
            for (i in lengths.indices) {
                if (d <= lengths[i] || i == lengths.lastIndex) {
                    val a = points[i]; val b = points[i+1]
                    val f = if (lengths[i] > 0f) (d/lengths[i]).coerceIn(0f,1f) else 0f
                    val yaw = if (reverse) atan2(a.x-b.x,a.z-b.z) else atan2(b.x-a.x,b.z-a.z)
                    return CityPoint(a.x+(b.x-a.x)*f,a.z+(b.z-a.z)*f) to yaw
                }
                d -= lengths[i]
            }
            return points.last() to 0f
        }
    }

    private fun make(a: CityPoint, b: CityPoint, speed: Float = 1.3f): Route {
        val start = CitySites.clearPoint(a)
        val end = CitySites.clearPoint(b)
        val points = path(start,end)
        return Route(points.ifEmpty { listOf(start) },speed)
    }

    private fun crossing(index: Int, side: Float): CityPoint {
        val b = CityTerrain.bridges[index]
        return if (b.width > b.depth) CityPoint(b.x+side*(b.width/2+5f),b.z)
            else CityPoint(b.x,b.z+side*(b.depth/2+5f))
    }

    val civilians: List<Route> by lazy {
        val market = CitySites.shop
        val lab = CitySites.lab
        listOf(
            make(CityPoint(market.worldX-20f,market.worldZ+12f),crossing(2,1f)),
            make(crossing(2,-1f),crossing(2,1f)),
            make(crossing(6,-1f),crossing(6,1f)),
            make(CityPoint(-120f,170f),CityPoint(-65f,195f)),
            make(CityPoint(lab.worldX-15f,lab.worldZ+12f),CityPoint(lab.worldX+18f,lab.worldZ+18f)),
            make(CityPoint(180f,-180f),CityPoint(240f,-170f)),
        )
    }
    val guards: List<Route> by lazy {
        val bridges = listOf(
            make(crossing(2,-1f),crossing(2,1f),1.4f),
            make(crossing(6,-1f),crossing(6,1f),1.4f)
        )
        val kinds = listOf(CityPlaces.Kind.TOWN_HALL,CityPlaces.Kind.OFFICE,
            CityPlaces.Kind.FISH,CityPlaces.Kind.BAKERY,CityPlaces.Kind.CATHEDRAL,
            CityPlaces.Kind.ACADEMY,CityPlaces.Kind.FORGE,CityPlaces.Kind.TAVERN)
        val segments = CityStreets.streets.flatMap { street ->
            street.points.zipWithNext().flatMap { (a,b) ->
                val length=hypot(b.x-a.x,b.z-a.z)
                if (length<24f) emptyList() else (1..(length/16f).toInt().coerceAtLeast(1)).map { n ->
                    val t=n.toFloat()/((length/16f).toInt().coerceAtLeast(1)+1)
                    val dx=(b.x-a.x)/length*7f; val dz=(b.z-a.z)/length*7f
                    CityPoint(a.x+(b.x-a.x)*t-dx,a.z+(b.z-a.z)*t-dz) to
                        CityPoint(a.x+(b.x-a.x)*t+dx,a.z+(b.z-a.z)*t+dz)
                }
            }
        }.filter { clearLine(it.first,it.second) }
        val used=mutableSetOf<Pair<CityPoint,CityPoint>>()
        val targets=kinds.map { kind -> CityPlaces.all.first { it.kind==kind }.door } +
            listOf(CityPoint(CitySites.lab.worldX,CitySites.lab.worldZ),CityPoint(650f,420f))
        val local=targets.map { target ->
            val segment=segments.filter { it !in used }.minByOrNull {
                hypot((it.first.x+it.second.x)/2-target.x,(it.first.z+it.second.z)/2-target.z)
            } ?: error("No patrol segment")
            used.add(segment)
            Route(listOf(segment.first,segment.second),1.4f)
        }
        (bridges+local).flatMapIndexed { i,r ->
            listOf(r.copy(phase=i*13.7,relief=0),r.copy(phase=i*13.7,relief=1))
        }
    }

}

/** Reuses a path while an actor returns to a moving patrol destination. */
class CityWalker(private val maxSearch: Int = 20000) {
    private var path = emptyList<CityPoint>()
    private var index = 0
    private var goal: CityPoint? = null
    private var retryDistance = 0f
    private var direct = false
    fun reset() { path = emptyList(); index = 0; goal = null; retryDistance = 0f; direct = false }
    fun canReach(x: Float, z: Float, tx: Float, tz: Float) =
        CityRoutes.clearLine(CityPoint(x,z),CityPoint(tx,tz))

    fun step(x: Float, z: Float, tx: Float, tz: Float, distance: Float): Pair<Float,Float> {
        if (distance <= 0f) return x to z
        val start = CityPoint(x,z)
        val target = CityPoint(tx,tz)
        val previous = goal
        if (direct && previous == target) return advance(start,target,distance)
        if (direct && previous!=null && hypot(tx-x,tz-z)<=2f && hypot(tx-previous.x,tz-previous.z)<=.5f) {
            val next=advance(start,target,distance)
            val clear=if (hypot(next.first-x,next.second-z)<=.3f)
                CityDecor.canStand(next.first,next.second) else
                CityRoutes.clearLine(start,CityPoint(next.first,next.second))
            if (clear) { goal=target; return next }
        }
        val sameGoal = previous != null && kotlin.math.hypot(previous.x-tx,previous.z-tz) <= 6f
        if (sameGoal && retryDistance > 0f) {
            retryDistance = (retryDistance-distance).coerceAtLeast(0f)
            return x to z
        }
        if ((!sameGoal || index >= path.size) && CityRoutes.clearLine(start,target)) {
            reset()
            goal=target
            direct=true
            return advance(start,target,distance)
        }
        if (!sameGoal || index >= path.size) {
            direct=false
            path = CityRoutes.path(start,target,maxSearch)
            index = 1
            goal = target
            if (path.isEmpty()) {
                retryDistance = 4f
                return x to z
            }
        }
        while (index < path.size && kotlin.math.hypot(path[index].x-x,path[index].z-z) < .05f) index++
        if (index >= path.size) return x to z
        val next = path[index]
        return advance(start,next,distance)
    }

    private fun advance(a: CityPoint, b: CityPoint, distance: Float): Pair<Float,Float> {
        val length = kotlin.math.hypot(b.x-a.x,b.z-a.z)
        val t = if (length == 0f) 0f else (distance/length).coerceAtMost(1f)
        return (a.x+(b.x-a.x)*t) to (a.z+(b.z-a.z)*t)
    }
}
