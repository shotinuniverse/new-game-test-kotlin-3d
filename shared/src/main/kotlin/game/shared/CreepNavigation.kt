package game.shared

import java.util.PriorityQueue
import kotlin.math.*

/** Ground navigation shared by the server and offline combat. */
class CreepNavigation(
    private val allowed: (Float, Float) -> Boolean = { _, _ -> true },
    private val cityWorld: Boolean = false,
) {
    private data class Cell(val x: Int, val z: Int)
    private data class Candidate(val cell: Cell, val cost: Int, val score: Int)
    private var goal: Cell? = null
    private val path = ArrayDeque<Cell>()

    fun reset() {
        goal = null
        path.clear()
    }

    private fun clear(x: Float, z: Float, tx: Float, tz: Float): Boolean {
        val steps = ceil(hypot(tx-x,tz-z)*10f).toInt().coerceAtLeast(1)
        return (1..steps).all { step ->
            val px = x+(tx-x)*step/steps
            val pz = z+(tz-z)*step/steps
            allowed(px, pz) && if (cityWorld) abs(px) <= CityMovement.LIMIT &&
                abs(pz) <= CityMovement.LIMIT && CityBuildings.canStand(px,pz)
            else abs(px) <= WorldCollision.MAP_LIMIT && abs(pz) <= WorldCollision.MAP_LIMIT &&
                !WorldCollision.blocked(px,Terrain.walkingHeight(px,pz),pz)
        }
    }

    fun canReach(x: Float, z: Float, tx: Float, tz: Float) = clear(x,z,tx,tz)

    fun step(x: Float, z: Float, tx: Float, tz: Float, distance: Float): Pair<Float,Float> {
        var targetX = tx
        var targetZ = tz
        if (clear(x,z,tx,tz)) {
            reset()
        } else {
            val end = Cell((tx*2).roundToInt(),(tz*2).roundToInt())
            if (goal != end || (path.isNotEmpty() && !clear(x,z,path.first().x/2f,path.first().z/2f))) {
                goal = end
                path.clear()
                findPath(x,z,end,tx,tz)
            }
            val next = path.firstOrNull() ?: return x to z
            targetX = next.x/2f
            targetZ = next.z/2f
        }
        val length = hypot(targetX-x,targetZ-z)
        val fraction = if (length > 0f) min(1f,distance/length) else 0f
        val nextX = x+(targetX-x)*fraction
        val nextZ = z+(targetZ-z)*fraction
        if (!clear(x, z, nextX, nextZ)) { reset(); return x to z }
        if (length <= distance && path.isNotEmpty()) path.removeFirst()
        return nextX to nextZ
    }

    private fun findPath(x: Float, z: Float, end: Cell, xTarget: Float, zTarget: Float) {
        fun heuristic(cell: Cell) = abs(cell.x-end.x)+abs(cell.z-end.z)
        val queue = PriorityQueue(compareBy<Candidate> { it.score }.thenBy { -it.cost })
        val parent = mutableMapOf<Cell,Cell>()
        val cost = mutableMapOf<Cell,Int>()
        val center = Cell((x*2).roundToInt(),(z*2).roundToInt())
        for (dx in -1..1) for (dz in -1..1) {
            val cell = Cell(center.x+dx,center.z+dz)
            if (!clear(x,z,cell.x/2f,cell.z/2f)) continue
            val startCost = (hypot(cell.x-2*x,cell.z-2*z)*10).roundToInt()
            cost[cell] = startCost
            queue.add(Candidate(cell,startCost,startCost+10*heuristic(cell)))
        }
        val offsets = listOf(Cell(1,0),Cell(-1,0),Cell(0,1),Cell(0,-1))
        repeat(1500) {
            val current = queue.poll() ?: return
            val cell = current.cell
            if (current.cost != cost[cell]) return@repeat
            if (cell == end || (heuristic(cell) <= 1 && clear(cell.x/2f,cell.z/2f,xTarget,zTarget))) {
                var node: Cell? = cell
                while (node != null) {
                    path.addFirst(node)
                    node = parent[node]
                }
                return
            }
            for (offset in offsets) {
                val next = Cell(cell.x+offset.x,cell.z+offset.z)
                val nextCost = current.cost+10
                if (nextCost >= (cost[next] ?: Int.MAX_VALUE)) continue
                if (!clear(cell.x/2f,cell.z/2f,next.x/2f,next.z/2f)) continue
                parent[next] = cell
                cost[next] = nextCost
                queue.add(Candidate(next,nextCost,nextCost+10*heuristic(next)))
            }
        }
    }
}
