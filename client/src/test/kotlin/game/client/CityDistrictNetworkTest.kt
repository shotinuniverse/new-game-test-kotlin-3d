package game.client

import game.shared.*
import java.net.URI
import java.io.File
import java.util.PriorityQueue
import kotlin.math.hypot
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/** Slow opt-in district trip through the real HTTP protocol. */
@EnabledIfEnvironmentVariable(named="CITY_DISTRICT_ACCEPTANCE_URL", matches="http://127\\.0\\.0\\.1:[0-9]+/game")
class CityDistrictNetworkTest {
    private fun distance(a: CityPoint,b: CityPoint) = hypot(a.x-b.x,a.z-b.z)
    private fun clear(a: CityPoint,b: CityPoint): Boolean {
        val n=ceil(distance(a,b)/.2f).toInt().coerceAtLeast(1)
        return (0..n).all { i ->
            val t=i.toFloat()/n
            CityDecor.canStand(a.x+(b.x-a.x)*t,a.z+(b.z-a.z)*t)
        }
    }
    private fun route(start: CityPoint): List<CityPoint> {
        fun point(k: Pair<Int,Int>) = CityPoint(start.x+k.first*2f,start.z+k.second*2f)
        val goals=CityStreets.streets.flatMap { it.points }
            .filter { distance(start,it) in 330f..370f && CityDecor.canStand(it.x,it.z) }
            .map { ((it.x-start.x)/2).roundToInt() to ((it.z-start.z)/2).roundToInt() }
            .distinct().shuffled(kotlin.random.Random(73)).take(12)
        val origin=0 to 0
        for (goal in goals) {
            val costs=mutableMapOf(origin to 0f)
            val previous=mutableMapOf<Pair<Int,Int>,Pair<Int,Int>>()
            val queue=PriorityQueue<Pair<Pair<Int,Int>,Float>>(compareBy { it.second })
            queue.add(origin to distance(start,point(goal)))
            val closed=mutableSetOf<Pair<Int,Int>>()
            while(queue.isNotEmpty()) {
                val current=queue.remove().first
                if(!closed.add(current)) continue
                if(current==goal) {
                    val path=mutableListOf(point(current))
                    var k=current
                    while(k!=origin) { k=previous.getValue(k); path.add(point(k)) }
                    return path.asReversed()
                }
                for (dx in -1..1) for (dz in -1..1) {
                    if(dx==0 && dz==0) continue
                    val next=current.first+dx to current.second+dz
                    if(kotlin.math.abs(next.first)>220 || kotlin.math.abs(next.second)>220 || next in closed) continue
                    val p=point(next)
                    if(!CityDecor.canStand(p.x,p.z) || !clear(point(current),p)) continue
                    val cost=costs.getValue(current)+distance(point(current),p)
                    if(cost < (costs[next] ?: Float.POSITIVE_INFINITY)) {
                        costs[next]=cost; previous[next]=current
                        queue.add(next to cost+distance(p,point(goal)))
                    }
                }
            }
        }
        error("No connected district route from $start to ${goals.size} candidate goals")
    }

    @Test fun districtRoundTrip() {
        val endpoint=URI.create(System.getenv("CITY_DISTRICT_ACCEPTANCE_URL"))
        val tokens=GameApi(endpoint.resolve("/")).use { listOf(it.guest().token,it.guest().token) }
        ServerLink(endpoint,tokens[0]).use { first -> ServerLink(endpoint,tokens[1]).use { second ->
            val a=first.join(); val b=second.join()
            assertTrue(a.siteProfile==SiteProfile.CITY && b.siteProfile==SiteProfile.CITY && a.selfId!=b.selfId)
            fun own(frame: WorldSnapshot) = frame.players.first { it.id==frame.selfId }
            val home=own(b).let { CityPoint(it.x,it.z) }
            val path=route(home)
            val samples=mutableListOf(home)
            for ((p,q) in path.zipWithNext()) {
                val n=ceil(distance(p,q)/.6f).toInt().coerceAtLeast(1)
                for (i in 1..n) {
                    val t=i.toFloat()/n
                    samples.add(CityPoint(p.x+(q.x-p.x)*t,p.z+(q.z-p.z)*t))
                }
            }
            var peak=0f
            var steps=0
            val initialIds=a.entities.filter { distance(home,CityPoint(it.x,it.z))<50f }.map { it.id }.toSet()
            assertTrue(initialIds.isNotEmpty())
            fun step(p: CityPoint) {
                Thread.sleep(170)
                val frame=second.reportPose(p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,0f)
                val actual=own(frame).let { CityPoint(it.x,it.z) }
                assertTrue(distance(p,actual)<1f,"Server rejected route at step $steps")
                peak=maxOf(peak,distance(home,actual))
                if (steps%25==0) first.move(0,0,0)
                steps++
            }
            for (p in samples.drop(1)) step(p)
            val far=second.snapshot
            assertTrue(peak>320f)
            assertTrue(far.entities.none { it.id in initialIds },"Distant snapshot retained initial entities")
            for (p in samples.asReversed().drop(1)) step(p)
            val back=second.snapshot
            val observed=first.move(0,0,0)
            assertTrue(distance(own(back).let { CityPoint(it.x,it.z) },home)<1f)
            val common=back.entities.map { it.id }.toSet().intersect(observed.entities.map { it.id }.toSet())
            assertTrue(common.isNotEmpty())
            File("build/reports/city-acceptance").apply { mkdirs() }.resolve("district-links.txt")
                .writeText("steps=$steps; peak_distance_m=$peak; shared_after_return=${common.size}; far_entities=${far.entities.size}\n")
        } }
    }
}
