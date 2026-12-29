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
            CityBuildings.canStand(a.x+(b.x-a.x)*t,a.z+(b.z-a.z)*t)
        }
    }

    /** A* on a local grid, followed by line-of-sight simplification. */
    fun path(start: CityPoint, end: CityPoint): List<CityPoint> {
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
        repeat(20000) {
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

    data class Route(val points: List<CityPoint>, val speed: Float = 1.3f) {
        private val lengths = points.zipWithNext { a,b -> hypot(b.x-a.x,b.z-a.z) }
        val distance = lengths.sum()
        /** Out and back, with a pause at both ends. */
        fun sample(seconds: Double): Pair<CityPoint,Float> {
            require(points.isNotEmpty())
            if (distance <= 0f) return points.first() to 0f
            val travel = distance/speed
            val pause = 8f
            val t = ((seconds % (2f*(travel+pause)) + 2f*(travel+pause)) % (2f*(travel+pause))).toFloat()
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
        listOf(
            make(crossing(2,-1f),crossing(2,1f),1.4f),
            make(CityPoint(CitySites.lab.worldX-12f,CitySites.lab.worldZ+14f),
                CityPoint(CitySites.lab.worldX+15f,CitySites.lab.worldZ+15f),1.4f),
        )
    }
}

/** Reuses a path while an actor returns to a moving patrol destination. */
class CityWalker {
    private var path = emptyList<CityPoint>()
    private var index = 0
    private var goal: CityPoint? = null
    fun reset() { path = emptyList(); index = 0; goal = null }
    fun canReach(x: Float, z: Float, tx: Float, tz: Float) =
        CityRoutes.clearLine(CityPoint(x,z),CityPoint(tx,tz))

    fun step(x: Float, z: Float, tx: Float, tz: Float, distance: Float): Pair<Float,Float> {
        if (distance <= 0f) return x to z
        val start = CityPoint(x,z)
        val target = CityPoint(tx,tz)
        if (CityRoutes.clearLine(start,target)) {
            reset()
            return advance(start,target,distance)
        }
        val previous = goal
        if (previous == null || kotlin.math.hypot(previous.x-tx,previous.z-tz) > 6f || index >= path.size) {
            path = CityRoutes.path(start,target)
            index = 1
            goal = target
        }
        while (index < path.size && kotlin.math.hypot(path[index].x-x,path[index].z-z) < .05f) index++
        if (index >= path.size) return x to z
        val next = path[index]
        if (!CityRoutes.clearLine(start,next)) { reset(); return x to z }
        return advance(start,next,distance)
    }

    private fun advance(a: CityPoint, b: CityPoint, distance: Float): Pair<Float,Float> {
        val length = kotlin.math.hypot(b.x-a.x,b.z-a.z)
        val t = if (length == 0f) 0f else (distance/length).coerceAtMost(1f)
        return (a.x+(b.x-a.x)*t) to (a.z+(b.z-a.z)*t)
    }
}
