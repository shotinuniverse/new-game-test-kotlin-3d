package game.shared

import kotlin.math.*
import java.util.PriorityQueue

/** Street circuits for complete horse-and-cart combinations. Distances are metres. */
object CityCarriages {
    const val FREIGHT = "city_freight_cart"
    const val COACH = "city_passenger_coach"
    const val LENGTH = 6.4f
    const val WIDTH = 2.2f

    data class Pose(val x: Float,val z: Float,val yaw: Float)
    data class VehiclePose(val body: Pose,val horse: Pose,val wheelAngle: Float,val speed: Float,
        val cargo: Float = 1f)
    data class Stop(val distance: Float,val seconds: Float)
    data class Circuit(val points: List<CityPoint>,val stops: List<Stop>,val depot: CityPoint? = null) {
        private val offsets=FloatArray(points.size).also { out ->
            for (i in 1 until points.size)
                out[i]=out[i-1]+hypot(points[i].x-points[i-1].x,points[i].z-points[i-1].z)
        }
        val length=offsets.last()
        fun at(distance: Float): Pose {
            var d=((distance%length)+length)%length
            var lo=0
            var hi=points.lastIndex
            while (lo+1<hi) {
                val mid=(lo+hi)/2
                if (offsets[mid]<=d) lo=mid else hi=mid
            }
            for (i in lo until points.lastIndex) {
                val a=points[i]; val b=points[i+1]
                val segment=offsets[i+1]-offsets[i]
                if (d<=offsets[i+1] || i==points.lastIndex-1) {
                    val t=((d-offsets[i])/segment).coerceIn(0f,1f)
                    return Pose(a.x+(b.x-a.x)*t,a.z+(b.z-a.z)*t,atan2(b.x-a.x,b.z-a.z))
                }
            }
            error("Empty circuit")
        }
        fun pose(distance: Float,speed: Float): VehiclePose {
            val horse=at(distance)
            // The rear axle follows the curve behind the horse.
            val rear=at(distance-3.8f)
            val front=at(distance-2.2f)
            val yaw=atan2(front.x-rear.x,front.z-rear.z)
            return VehiclePose(Pose((front.x+rear.x)/2,(front.z+rear.z)/2,yaw),horse,
                distance/.48f,speed)
        }
    }

    private data class Edge(val to: Int,val length: Float,val primary: Boolean)
    private data class Node(val id: Int,val cost: Float)
    private data class Road(val a: CityPoint,val b: CityPoint,val width: Float)
    private val roads by lazy {
        val cells=mutableMapOf<Pair<Int,Int>,MutableList<Road>>()
        for (street in CityStreets.streets) for ((a,b) in street.points.zipWithNext()) {
            val road=Road(a,b,street.halfWidth)
            for (z in floor((minOf(a.z,b.z)-12)/32).toInt()..floor((maxOf(a.z,b.z)+12)/32).toInt())
                for (x in floor((minOf(a.x,b.x)-12)/32).toInt()..floor((maxOf(a.x,b.x)+12)/32).toInt())
                    cells.getOrPut(x to z) { mutableListOf() }.add(road)
        }
        cells
    }
    private fun onRoad(p: Pose,margin: Float=1f): Boolean =
        roads[floor(p.x/32).toInt() to floor(p.z/32).toInt()].orEmpty().any { road ->
            val a=road.a; val b=road.b
            val dx=b.x-a.x; val dz=b.z-a.z
            val t=(((p.x-a.x)*dx+(p.z-a.z)*dz)/(dx*dx+dz*dz)).coerceIn(0f,1f)
            hypot(p.x-a.x-t*dx,p.z-a.z-t*dz)<=road.width-margin
        }

    /** Round each corner with a quadratic curve before checking the whole swept envelope. */
    private fun rounded(raw: List<CityPoint>): List<CityPoint> {
        val corners=raw.dropLast(1)
        if (corners.size<3) return emptyList()
        val result=mutableListOf<CityPoint>()
        for (i in corners.indices) {
            val a=corners[(i+corners.size-1)%corners.size]
            val b=corners[i]; val c=corners[(i+1)%corners.size]
            val ab=hypot(b.x-a.x,b.z-a.z); val bc=hypot(c.x-b.x,c.z-b.z)
            if (ab<.1f || bc<.1f) return emptyList()
            val dot=((b.x-a.x)*(c.x-b.x)+(b.z-a.z)*(c.z-b.z))/(ab*bc)
            if (dot<-.55f) return emptyList()
            val cut=minOf(10f,ab*.4f,bc*.4f)
            val p=CityPoint(b.x+(a.x-b.x)*cut/ab,b.z+(a.z-b.z)*cut/ab)
            val q=CityPoint(b.x+(c.x-b.x)*cut/bc,b.z+(c.z-b.z)*cut/bc)
            for (j in 0..16) {
                val t=j/16f; val u=1-t
                result.add(CityPoint(u*u*p.x+2*u*t*b.x+t*t*q.x,u*u*p.z+2*u*t*b.z+t*t*q.z))
            }
        }
        result.add(result.first())
        return result.zipWithNext().let { pairs ->
            val dense=mutableListOf(result.first())
            for ((a,b) in pairs) {
                val n=ceil(hypot(b.x-a.x,b.z-a.z)/1f).toInt().coerceAtLeast(1)
                for (j in 1..n) {
                    val t=j.toFloat()/n
                    val p=CityPoint(a.x+(b.x-a.x)*t,a.z+(b.z-a.z)*t)
                    if (hypot(p.x-dense.last().x,p.z-dense.last().z)>.01f) dense.add(p)
                }
            }
            dense
        }
    }

    fun clear(p: VehiclePose): Boolean {
        fun safe(x: Float,z: Float,r: Float) =
            CityDecor.canStand(x,z,r) && !CityTerrain.isWater(x,z)
        if (!safe(p.horse.x,p.horse.z,.85f)) return false
        val b=p.body
        val sx=cos(b.yaw); val sz=-sin(b.yaw)
        val fx=sin(b.yaw); val fz=cos(b.yaw)
        for (along in listOf(-1.2f,0f,1.2f)) for (side in listOf(-.9f,.9f))
            if (!safe(b.x+fx*along+sx*side,b.z+fz*along+sz*side,.18f)) return false
        for (t in 1..3) {
            val f=t/4f
            if (!safe(b.x+(p.horse.x-b.x)*f,b.z+(p.horse.z-b.z)*f,.22f)) return false
        }
        return true
    }

    val circuit: Circuit by lazy { buildCircuit(false) }
    val coachCircuit: Circuit by lazy { buildCircuit(true) }
    private fun buildCircuit(coach: Boolean): Circuit {
        val vertices=mutableListOf<CityPoint>()
        val ids=mutableMapOf<Pair<Int,Int>,Int>()
        fun vertex(p: CityPoint): Int = ids.getOrPut((p.x*10).roundToInt() to (p.z*10).roundToInt()) {
            vertices.add(p); vertices.lastIndex
        }
        val links=mutableListOf<Triple<Int,Int,Boolean>>()
        for (street in CityStreets.streets) for ((a,b) in street.points.zipWithNext()) {
            val u=vertex(a); val v=vertex(b)
            if (u!=v) links.add(Triple(u,v,street.primary))
        }
        val adjacency=Array(vertices.size) { mutableListOf<Edge>() }
        for ((u,v,primary) in links.distinctBy { minOf(it.first,it.second) to maxOf(it.first,it.second) }) {
            val a=vertices[u]; val b=vertices[v]; val d=hypot(a.x-b.x,a.z-b.z)
            adjacency[u].add(Edge(v,d,primary)); adjacency[v].add(Edge(u,d,primary))
        }
        val market=CityPlaces.all.first { it.kind==CityPlaces.Kind.FISH }.door
        val candidates=links.filter { !coach || it.third }.sortedBy { (u,v,primary) ->
            minOf(hypot(vertices[u].x-market.x,vertices[u].z-market.z),
                hypot(vertices[v].x-market.x,vertices[v].z-market.z)) + if (primary) 0f else 12f
        }
        var best: Circuit?=null
        var bestScore=Float.MAX_VALUE
        for ((u,v,_) in candidates.take(300)) {
            // Find the alternate side of the block, excluding the chosen street edge.
            val costs=FloatArray(vertices.size) { Float.MAX_VALUE }
            val parent=IntArray(vertices.size) { -1 }
            val queue=PriorityQueue(compareBy<Node> { it.cost }.thenBy { it.id })
            costs[u]=0f; queue.add(Node(u,0f))
            while (queue.isNotEmpty()) {
                val n=queue.poll()
                if (n.cost!=costs[n.id]) continue
                if (n.id==v) break
                for (edge in adjacency[n.id]) {
                    if ((n.id==u && edge.to==v) || (n.id==v && edge.to==u)) continue
                    val cost=n.cost+edge.length*(if (edge.primary) 1f else if (coach) 3f else 1.15f)
                    if (cost<costs[edge.to]) {
                        costs[edge.to]=cost; parent[edge.to]=n.id; queue.add(Node(edge.to,cost))
                    }
                }
            }
            if (parent[v]<0) continue
            val path=mutableListOf<Int>()
            var cursor=v
            while (cursor>=0) { path.add(cursor); if (cursor==u) break; cursor=parent[cursor] }
            if (path.last()!=u) continue
            path.reverse()
            val raw=path.map { vertices[it] }+vertices[u]
            val points=rounded(raw)
            if (points.size<10) continue
            val base=Circuit(points,emptyList())
            if (base.length !in 80f..1200f) continue
            if ((0 until ceil(base.length/2).toInt()).any {
                    val p=base.pose(it*2f,0f)
                    !clear(p) || !onRoad(p.horse,.75f) || !onRoad(p.body,1f)
                }) continue
            var nearest=0f; var nearestD=Float.MAX_VALUE
            for (d in 0 until base.length.toInt()) {
                val p=base.at(d.toFloat())
                val distance=hypot(p.x-market.x,p.z-market.z)
                if (distance<nearestD) { nearestD=distance; nearest=d.toFloat() }
            }
            val secondary=path.zipWithNext().count { (a,b) ->
                adjacency[a].firstOrNull { it.to==b }?.primary!=true
            }
            val score=nearestD+base.length*.025f+secondary*(if (coach) 30f else 1.5f)
            if (score<bestScore) {
                bestScore=score
                best=Circuit(points,listOf(Stop(nearest,14f),Stop((nearest+base.length*.5f)%base.length,10f)))
            }
        }
        val selected=checkNotNull(best) { "No clear carriage circuit found in city street graph" }
        if (coach) return selected
        // Use an existing doorway as the storehouse entrance, outside the carriageway.
        val midpoint=selected.at(selected.stops[1].distance)
        val anchor=CityPoint(midpoint.x+cos(midpoint.yaw)*6f,midpoint.z-sin(midpoint.yaw)*6f)
        val depot=CityPlaces.residentialDoors(listOf(anchor)).firstOrNull()
        return if (depot==null) selected else {
            var distance=selected.stops[1].distance
            var nearest=Float.MAX_VALUE
            for (i in 0 until selected.length.toInt()) {
                val p=selected.at(i.toFloat())
                val d=hypot(p.x-depot.x,p.z-depot.z)
                val marketDistance=abs(i-selected.stops[0].distance)
                if (marketDistance>20f && d<nearest) { nearest=d; distance=i.toFloat() }
            }
            selected.copy(stops=listOf(selected.stops[0],Stop(distance,10f)),depot=depot)
        }
    }

    class Traffic {
        private data class Car(val id: Long,val type: String,var distance: Float,var speed: Float=0f,
            var wait: Float=0f,var served: Int=-1,var blocked: Float=0f,var lateral: Float=0f,
            var cargo: Float=1f)
        private val cars by lazy {
            val c=circuit
            val coach=coachCircuit
            listOf(Car(6000,FREIGHT,(c.stops[0].distance+15f)%c.length),
                Car(6001,COACH,(coach.stops[0].distance+coach.length*.55f+15f)%coach.length))
        }
        private fun route(car: Car) = if (car.type==COACH) coachCircuit else circuit
        private fun separation(a: VehiclePose,b: VehiclePose): Float {
            fun distance(p: Pose,q: Pose)=hypot(p.x-q.x,p.z-q.z)
            return minOf(distance(a.horse,b.horse),distance(a.horse,b.body),
                distance(a.body,b.horse),distance(a.body,b.body))
        }
        private fun pose(car: Car,distance: Float=car.distance,side: Float=car.lateral,
                         speed: Float=car.speed): VehiclePose {
            val p=route(car).pose(distance,speed)
            fun shift(v: Pose)=v.copy(x=v.x+cos(v.yaw)*side,z=v.z-sin(v.yaw)*side)
            return p.copy(body=shift(p.body),horse=shift(p.horse),cargo=car.cargo)
        }
        private val bays by lazy {
            circuit.stops.map { stop ->
                listOf(1.25f,-1.25f).firstOrNull { side ->
                    val p=pose(cars.first(),stop.distance,side,0f)
                    onRoad(p.body) && onRoad(p.horse) && clear(p)
                } ?: 0f
            }
        }
        /** Stable ID order reserves space for the first vehicle at conflicts. */
        fun update(dt: Float,obstacles: List<CityPoint> = emptyList()) {
            val step=dt.coerceIn(0f,.2f)
            for (car in cars) {
                val c=route(car)
                if (car.wait>0f) {
                    car.wait=(car.wait-step).coerceAtLeast(0f)
                    val fraction=(car.wait/c.stops[car.served].seconds).coerceIn(0f,1f)
                    car.cargo=if (car.served==0) fraction else 1f-fraction
                    car.speed=0f
                    continue
                }
                val maxSpeed=if (car.type==FREIGHT) 1.65f else 2.15f
                val stop=if (car.type==COACH) -1 else c.stops.indexOfFirst {
                    val d=((it.distance-car.distance%c.length)+c.length)%c.length
                    d<.35f
                }
                if (stop>=0 && car.served!=stop) {
                    car.wait=c.stops[stop].seconds; car.served=stop; car.speed=0f; continue
                }
                val nextStop=if (car.type==COACH) c.length else c.stops.mapIndexedNotNull { i,s ->
                    val d=((s.distance-car.distance%c.length)+c.length)%c.length
                    if (i==car.served && (d<3f || d>c.length-3f)) null else d
                }.minOrNull() ?: c.length
                if (car.served>=0) {
                    val d=((c.stops[car.served].distance-car.distance%c.length)+c.length)%c.length
                    if (d>3f && d<c.length-3f) car.served=-1
                }
                fun conflict(p: VehiclePose): Boolean = obstacles.any {
                    hypot(it.x-p.horse.x,it.z-p.horse.z)<2.8f ||
                        hypot(it.x-p.body.x,it.z-p.body.z)<2.7f
                } || cars.any { other -> other!==car && separation(p,pose(other))<4.6f }
                // Reserve the approach to a crossing in stable ID order.
                fun reserved(p: VehiclePose): Boolean = cars.any { other ->
                    if (other.id>=car.id || other.speed<=.01f) false else {
                        val q=pose(other,other.distance+other.speed*2f)
                        val crossing=abs(sin(p.horse.yaw-q.horse.yaw))>.55f
                        crossing && separation(p,q)<4.6f
                    }
                }
                val clearance=(1..6).firstOrNull {
                    val p=pose(car,car.distance+it)
                    conflict(p) || reserved(p)
                }?.toFloat() ?: Float.MAX_VALUE
                val desired=minOf(maxSpeed,sqrt(2f*1.2f*nextStop.coerceAtLeast(0f)),
                    sqrt(2f*1.2f*(clearance-1f).coerceAtLeast(0f)))
                val speed=(car.speed+(desired-car.speed).coerceIn(-2f*step,1.1f*step)).coerceAtLeast(0f)
                val distance=minOf(speed*step,nextStop)
                fun blocked(p: VehiclePose) = conflict(p) || reserved(p)
                val candidate=pose(car,car.distance+distance,speed=speed)
                if (blocked(candidate)) {
                    car.speed=0f; car.blocked+=step
                    // After waiting, try a small passing lane within the surveyed road.
                    if (car.blocked>3f) {
                        val side=listOf(1f,-1f,1.7f,-1.7f).firstOrNull {
                            val p=pose(car,car.distance+2f,it,0f)
                            onRoad(p.horse) && onRoad(p.body) && clear(p) && !blocked(p)
                        }
                        if (side!=null) {
                            val next=car.lateral+(side-car.lateral).coerceIn(-step*.45f,step*.45f)
                            val p=pose(car,car.distance,next,0f)
                            if (clear(p) && !blocked(p)) car.lateral=next
                            // Advance toward the passing lane while maintaining clearance.
                            val ahead=pose(car,car.distance+distance,next,speed)
                            if (clear(ahead) && !blocked(ahead)) {
                                car.distance+=distance; car.speed=speed
                            }
                        }
                    }
                } else {
                    car.distance+=distance; car.speed=speed; car.blocked=0f
                    val bay=if (car.type!=FREIGHT) 0f else c.stops.indices.maxByOrNull { i ->
                        val delta=abs(((car.distance%c.length)-c.stops[i].distance+c.length*1.5f)%c.length-c.length*.5f)
                        delta.let { 10f-it }
                    }?.let { i ->
                        val delta=abs(((car.distance%c.length)-c.stops[i].distance+c.length*1.5f)%c.length-c.length*.5f)
                        bays[i]*((10f-delta)/5f).coerceIn(0f,1f)
                    } ?: 0f
                    if (car.lateral!=bay) {
                        val next=car.lateral+(bay-car.lateral).coerceIn(-step*.45f,step*.45f)
                        val p=pose(car,car.distance,next,speed)
                        if (clear(p) && !blocked(p)) car.lateral=next
                    }
                }
            }
        }
        fun snapshots(observer: CityPoint? = null): List<EntitySnapshot> = cars.mapNotNull { car ->
            val p=pose(car)
            if (observer!=null && hypot(p.horse.x-observer.x,p.horse.z-observer.z)>CityInterest.SNAPSHOT) null
            else EntitySnapshot(car.id,p.horse.x,CityTerrain.walkingHeight(p.horse.x,p.horse.z),
                p.horse.z,p.horse.yaw,car.type,1,1,vehicle=p)
        }
    }
}
