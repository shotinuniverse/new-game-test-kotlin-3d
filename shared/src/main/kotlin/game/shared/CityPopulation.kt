package game.shared

import kotlin.math.*
import kotlin.random.Random

/** The same population is simulated in the local world and on the server. */
object CityPopulation {
    const val COUNT = 5000
    private const val HOUSEHOLDS = 1000
    const val FIRST_ID = 10000L
    enum class WalkArea { MAIN, SECONDARY, COURTYARD, PLAZA }
    data class StreetWalk(val a: CityPoint,val b: CityPoint,val area: WalkArea = WalkArea.COURTYARD)
    data class Visit(val counter: CityPoint,val door: CityPoint,val lookAt: CityPoint)
    data class Person(val id: Long, val home: CityPoint, val work: CityPlaces.Place,
        val offset: Int, val nightShift: Boolean, val leisure: CityPoint, val workPoint: CityPoint,
        val delivery: CityPoint, val waiting: CityPoint, val street: StreetWalk?, val visit: Visit?,
        val commutes: Boolean = true)

    private fun walkClear(walk: StreetWalk): Boolean {
        val steps=ceil(hypot(walk.b.x-walk.a.x,walk.b.z-walk.a.z)/.4f).toInt().coerceAtLeast(1)
        return (0..steps).all {
            val t=it.toFloat()/steps
            CityDecor.canStand(walk.a.x+(walk.b.x-walk.a.x)*t,walk.a.z+(walk.b.z-walk.a.z)*t,.55f)
        }
    }

    /** Sidewalk sections shared by nearby residents. */
    private fun sidewalks(): Map<Pair<Int,Int>,List<StreetWalk>> {
        val cells=mutableMapOf<Pair<Int,Int>,MutableList<StreetWalk>>()
        fun cell(v: Float) = floor(v/64f).toInt()
        for (street in CityStreets.streets) for ((a,b) in street.points.zipWithNext()) {
            val length=hypot(b.x-a.x,b.z-a.z)
            if (length<18f) continue
            val ux=(b.x-a.x)/length
            val uz=(b.z-a.z)/length
            val count=(length/18f).toInt().coerceAtLeast(1)
            for (n in 0 until count) for (side in listOf(-1f,1f)) {
                val d=length*(n+.5f)/count
                val x=a.x+ux*d-uz*side*(street.halfWidth+.8f)
                val z=a.z+uz*d+ux*side*(street.halfWidth+.8f)
                val area=if (street.primary) WalkArea.MAIN else WalkArea.SECONDARY
                val longWalk=StreetWalk(CityPoint(x-ux*24f,z-uz*24f),CityPoint(x+ux*24f,z+uz*24f),area)
                val walk=if (walkClear(longWalk)) longWalk else
                    StreetWalk(CityPoint(x-ux*6f,z-uz*6f),CityPoint(x+ux*6f,z+uz*6f),area)
                if (walkClear(walk))
                    cells.getOrPut(cell(x) to cell(z)) { mutableListOf() }.add(walk)
            }
        }
        return cells
    }

    private fun pedestrianRoutes(sidewalks: Map<Pair<Int,Int>,List<StreetWalk>>): List<StreetWalk> = buildList {
        addAll(sidewalks.values.flatten())
        for (yard in CityStreets.yards) for ((a,b) in yard.zipWithNext()) {
            if (hypot(a.x-b.x,a.z-b.z)>=3f) {
                val walk=StreetWalk(a,b,WalkArea.COURTYARD)
                if (walkClear(walk)) add(walk)
            }
        }
        for (place in CityPlaces.all.filter { it.kind in setOf(CityPlaces.Kind.TOWN_HALL,
            CityPlaces.Kind.OFFICE,CityPlaces.Kind.CATHEDRAL,CityPlaces.Kind.CHURCH) }) {
            val width=if (place.kind==CityPlaces.Kind.TOWN_HALL) 20f else 11f
            fun point(side: Float,depth: Float)=CityPoint(place.door.x+place.nz*side+place.nx*depth,
                place.door.z-place.nx*side+place.nz*depth)
            for (depth in listOf(4f,8f,12f,15f)) {
                var start: CityPoint?=null
                var last: CityPoint?=null
                for (n in 0..40) {
                    val p=point(-width+2*width*n/40f,depth)
                    if (CityDecor.canStand(p.x,p.z,.65f)) {
                        if (start==null) start=p
                        last=p
                    } else {
                        if (start!=null && last!=null && hypot(last.x-start.x,last.z-start.z)>3f)
                            add(StreetWalk(start,last,WalkArea.PLAZA))
                        start=null; last=null
                    }
                }
                if (start!=null && last!=null && hypot(last.x-start.x,last.z-start.z)>3f)
                    add(StreetWalk(start,last,WalkArea.PLAZA))
            }
        }
    }

    val people: List<Person> by lazy {
        val yards = CityPlaces.residentialDoors(CityStreets.yards.map { it.first() })
            .distinct().shuffled(Random(73))
        check(yards.isNotEmpty()) { "No residential entrances" }
        val localKinds=listOf(CityPlaces.Kind.STORE,CityPlaces.Kind.BAKERY,CityPlaces.Kind.CLOTH,
            CityPlaces.Kind.HOUSEWARES,CityPlaces.Kind.FORGE,CityPlaces.Kind.TAVERN)
        val localPlaces=yards.mapIndexedNotNull { i,door ->
            val candidates=(0 until 16).map { n ->
                val angle=n*PI.toFloat()/8
                CityPoint(door.x+cos(angle)*1.5f,door.z+sin(angle)*1.5f)
            }.filter { CityRoutes.clearLine(door,it) }
            val work=candidates.firstOrNull() ?: return@mapIndexedNotNull null
            val dx=(work.x-door.x)/1.5f
            val dz=(work.z-door.z)/1.5f
            CityPlaces.Place(-1_000_000-i,localKinds[i%localKinds.size],door,work,
                work,work,dx,dz,door,0f)
        }
        val places = CityPlaces.all + localPlaces
        val sidewalks=sidewalks()
        val fixedIds=CityPlaces.all.mapTo(hashSetOf()) { it.id }
        val workPoints = places.associate { place ->
            val spots=mutableListOf(place.work)
            for (out in 0..3) for (side in listOf(-1f,1f,-2f,2f,-3f,3f)) {
                val point=CityPoint(place.work.x+place.nz*side*1.25f+place.nx*out*1.25f,
                    place.work.z-place.nx*side*1.25f+place.nz*out*1.25f)
                if (spots.size<6 && spots.all { hypot(it.x-point.x,it.z-point.z)>=1.1f } &&
                    CityRoutes.clearLine(place.work,point) && CityRoutes.clearLine(place.door,point)) spots.add(point)
            }
            place.id to spots
        }
        val used=mutableMapOf<Int,Int>()
        val visitors=mutableMapOf<Int,Int>()
        val counterPositions=mutableListOf<CityPoint>()
        val stallFocus=mutableMapOf<Int,CityPoint>()
        val counters=places.associate { place ->
            val cx=floor(place.door.x/64f).toInt()
            val cz=floor(place.door.z/64f).toInt()
            val stall=if (place.id in fixedIds) (-1..1).flatMap { z -> (-1..1).flatMap { x ->
                CityDecor.inChunk(cx+x,cz+z)
            } }.filter { it.kind==CityDecor.Kind.STALL }
                .minByOrNull { hypot(it.x-place.door.x,it.z-place.door.z) }
                ?.takeIf { hypot(it.x-place.door.x,it.z-place.door.z)<12f } else null
            val counter=stall?.let { s ->
                (0 until 16).asSequence().map { n ->
                    val a=n*PI.toFloat()/8
                    CityPoint(s.x+cos(a)*1.8f,s.z+sin(a)*1.8f)
                }.filter { CityRoutes.clearLine(place.door,it) }
                    .minByOrNull { hypot(it.x-place.door.x,it.z-place.door.z) }
            } ?: place.waiting
            if (stall!=null && counter!=place.waiting) stallFocus[place.id]=CityPoint(stall.x,stall.z)
            place.id to counter
        }
        val fixedHomes=mutableMapOf<Int,CityPoint>()
        val households=buildList {
            for (i in 0 until HOUSEHOLDS) {
                val fixed=if (i<CityPlaces.all.size*4) CityPlaces.all[i%CityPlaces.all.size] else null
                val home=if (fixed!=null) {
                    fixedHomes.getOrPut(fixed.id) {
                        val nearby=yards.sortedBy { hypot(it.x-fixed.door.x,it.z-fixed.door.z) }.take(20)
                        nearby.firstOrNull { CityRoutes.clearLine(it,fixed.door) }
                            ?: checkNotNull(nearby.firstOrNull { CityRoutes.path(it,fixed.door).isNotEmpty() })
                                { "No home near ${fixed.kind}" }
                    }
                } else yards[(i-CityPlaces.all.size*4)%yards.size]
                val available=places.filter { (used[it.id] ?: 0)<workPoints.getValue(it.id).size }
                val ordered=available.sortedBy {
                    val d=hypot(it.door.x-home.x,it.door.z-home.z)
                    d + (if (it.id in fixedIds) 18f else 0f) +
                        (if (d<6f) 30f else 0f)
                }
                val work=fixed ?: checkNotNull(ordered.firstOrNull {
                    val spot=workPoints.getValue(it.id)[used[it.id] ?: 0]
                    CityRoutes.clearLine(home,it.door) && CityRoutes.clearLine(home,spot)
                })
                    { "No local workplace for resident $i" }
                val slot=used[work.id] ?: 0
                used[work.id]=slot+1
                val workPoint=workPoints.getValue(work.id)[slot]
                val leisure=(0 until 16).asSequence().map { n ->
                    val angle=(n+i%16+slot*4)*PI.toFloat()/8
                    CityPoint(workPoint.x+cos(angle)*3f,workPoint.z+sin(angle)*3f)
                }.firstOrNull { CityRoutes.clearLine(workPoint,it) && CityRoutes.clearLine(home,it) } ?: workPoint
                fun accessible(point: CityPoint) = CityRoutes.clearLine(home,point) &&
                    CityRoutes.clearLine(workPoint,point)
                val cx=floor(workPoint.x/64f).toInt()
                val cz=floor(workPoint.z/64f).toInt()
                val section=(-1..1).flatMap { z -> (-1..1).flatMap { x ->
                    sidewalks[cx+x to cz+z].orEmpty()
                } }.sortedBy { minOf(hypot(it.a.x-workPoint.x,it.a.z-workPoint.z),
                    hypot(it.b.x-workPoint.x,it.b.z-workPoint.z)) }
                    .take(12).firstOrNull {
                        CityRoutes.clearLine(workPoint,it.a) && CityRoutes.clearLine(workPoint,it.b)
                    }
                val street=section?.let {
                    val length=hypot(it.b.x-it.a.x,it.b.z-it.a.z)
                    val dx=(it.b.x-it.a.x)/length
                    val dz=(it.b.z-it.a.z)/length
                    val along=(i%7-3)*.45f
                    val across=(i%3-1)*.35f
                    fun offset(p: CityPoint) = CityPoint(p.x+dx*along-dz*across,p.z+dz*along+dx*across)
                    val shifted=StreetWalk(offset(it.a),offset(it.b),it.area)
                    if (walkClear(shifted) &&
                        CityRoutes.clearLine(workPoint,shifted.a) && CityRoutes.clearLine(workPoint,shifted.b))
                        shifted else it
                } ?: (sequence {
                    for (radius in listOf(8f,5f,3f)) for (n in 0 until 16) {
                        val angle=(n+i%16)*PI.toFloat()/8
                        yield(StreetWalk(workPoint,CityPoint(workPoint.x+cos(angle)*radius,
                            workPoint.z+sin(angle)*radius)))
                    }
                }.firstOrNull { walkClear(it) })
                val visit=places.asSequence().filter {
                    it.id!=work.id && (visitors[it.id] ?: 0)<(if (it.id in fixedIds) 16 else 5) &&
                        hypot(it.door.x-workPoint.x,it.door.z-workPoint.z)<60f
                }.sortedBy {
                    hypot(it.door.x-workPoint.x,it.door.z-workPoint.z) +
                        (if (it.id in fixedIds) 0f else 20f)
                }.mapNotNull { place ->
                    val center=counters.getValue(place.id)
                    val counter=sequence {
                        yield(center)
                        for (radius in listOf(1.2f,2.4f,3.6f)) for (n in 0 until 12) {
                            val angle=(n+i%12)*PI.toFloat()/6
                            yield(CityPoint(center.x+cos(angle)*radius,center.z+sin(angle)*radius))
                        }
                    }.firstOrNull { p ->
                        counterPositions.none { hypot(it.x-p.x,it.z-p.z)<1.15f } &&
                            CityRoutes.clearLine(workPoint,p) && CityRoutes.clearLine(p,place.door)
                    }
                    if (counter==null) null else place to counter
                }.firstOrNull()?.let { (place,counter) ->
                    visitors[place.id]=(visitors[place.id] ?: 0)+1
                    counterPositions.add(counter)
                    Visit(counter,place.door,stallFocus[place.id] ?: place.door)
                }
                val night = work.kind == CityPlaces.Kind.TAVERN || work.kind == CityPlaces.Kind.BROTHEL
                add(Person(FIRST_ID+i,home,work,(i*37)%61-30,night,leisure,workPoint,
                    if (accessible(work.delivery)) work.delivery else workPoint,
                    if (accessible(work.waiting)) work.waiting else leisure,street,visit))
            }
        }
        check(households.size==HOUSEHOLDS)
        // Several people can live at one entrance. Give each a separate daily route and work spot.
        val routes=pedestrianRoutes(sidewalks).groupBy { it.area }
        val routeCells=routes.mapValues { (_,paths) -> paths.groupBy {
            floor((it.a.x+it.b.x)/128f).toInt() to floor((it.a.z+it.b.z)/128f).toInt()
        } }
        val assigned=mutableMapOf<StreetWalk,Int>()
        List(COUNT) { i ->
            val household=households[i%HOUSEHOLDS]
            val member=i/HOUSEHOLDS
            val person=if (member==0) household else {
                val angle=(member*2.39996f+(i%17)*.37f)
                val spot=CityPoint(household.workPoint.x+cos(angle)*(1f+member*.65f),
                    household.workPoint.z+sin(angle)*(1f+member*.65f))
                val workPoint=if (CityRoutes.clearLine(household.workPoint,spot) &&
                    (household.street?.let { CityRoutes.clearLine(spot,it.a) && CityRoutes.clearLine(spot,it.b) } ?: true))
                    spot else household.workPoint
                val street=household.street?.let { s ->
                    val length=hypot(s.b.x-s.a.x,s.b.z-s.a.z)
                    val dx=(s.b.x-s.a.x)/length; val dz=(s.b.z-s.a.z)/length
                    val side=(member-2.5f)*.32f
                    fun shift(p: CityPoint)=CityPoint(p.x-dz*side,p.z+dx*side)
                    val shifted=StreetWalk(shift(s.a),shift(s.b),s.area)
                    if (walkClear(shifted) &&
                        CityRoutes.clearLine(workPoint,shifted.a) && CityRoutes.clearLine(workPoint,shifted.b)) shifted else s
                }
                household.copy(id=FIRST_ID+i,offset=(i*37)%61-30,workPoint=workPoint,street=street,
                    visit=if (member==1) household.visit else null)
            }
            val roll=(i*37)%100
            val area=when (roll) {
                in 0..4 -> WalkArea.PLAZA
                in 5..64 -> WalkArea.MAIN
                in 65..94 -> WalkArea.SECONDARY
                else -> WalkArea.COURTYARD
            }
            val candidates=if (area==WalkArea.PLAZA) routes[area].orEmpty() else {
                val cx=floor(person.workPoint.x/64f).toInt()
                val cz=floor(person.workPoint.z/64f).toInt()
                (-2..2).flatMap { z -> (-2..2).flatMap { x -> routeCells[area]?.get(cx+x to cz+z).orEmpty() } }
            }
            val ranked=(if (candidates.isEmpty()) routes[area].orEmpty() else candidates).sortedBy { route ->
                val d=hypot((route.a.x+route.b.x)*.5f-person.workPoint.x,
                    (route.a.z+route.b.z)*.5f-person.workPoint.z)
                d+(assigned[route] ?: 0)*2.5f + ((route.a.x.toInt()*31+route.a.z.toInt()*17+i*13) and 15)
            }
            val direct=ranked.asSequence().take(24).firstOrNull {
                CityRoutes.clearLine(person.workPoint,it.a) && CityRoutes.clearLine(person.workPoint,it.b)
            }
            val route=direct ?: ranked.firstOrNull() ?: person.street
            if (route!=null) assigned[route]=(assigned[route] ?: 0)+1
            val commutes=direct!=null && area!=WalkArea.PLAZA
            person.copy(street=route,commutes=commutes,visit=if (!commutes) null else person.visit)
        }
    }

    data class Goal(val point: CityPoint, val indoors: Boolean, val lookAt: CityPoint? = null)

    private fun sidewalkGoal(person: Person, street: StreetWalk, minute: Int, fraction: Double): Goal {
        val length=hypot(street.b.x-street.a.x,street.b.z-street.a.z)
        val travel=length/(1.15f+(person.id%7)*.055f)
        val clock=minute+fraction+(person.id%997)*.137
        val leg=((clock% (2*travel))+(2*travel))%(2*travel)
        val t=((if (leg<travel) leg else 2*travel-leg)/travel).toFloat()
        return Goal(CityPoint(street.a.x+(street.b.x-street.a.x)*t,
            street.a.z+(street.b.z-street.a.z)*t),false)
    }

    /** Minutes are world minutes. Offsets are stable across restarts. */
    fun goal(person: Person, millis: Long, forceDay: Boolean = WorldTime.FORCE_DAY): Goal {
        val clockMinute=Math.floorMod(millis / 1000L,1440L).toInt()
        val scheduleMinute=if (forceDay) 8*60+Math.floorMod(clockMinute,8*60) else clockMinute
        val minute = Math.floorMod(scheduleMinute+person.offset,1440)
        val fraction=Math.floorMod(millis,1000L)/1000.0
        val work = person.work
        if (!person.commutes && person.street!=null && forceDay)
            return sidewalkGoal(person,person.street,clockMinute+person.offset,fraction)
        fun walkOrWork(): Goal = person.street?.let { sidewalkGoal(person,it,clockMinute+person.offset,fraction) }
            ?: Goal(if (Math.floorMod(minute+person.id.toInt(),32)<16) person.leisure else person.workPoint,false)
        if (person.nightShift && (minute >= 22*60 || minute < 5*60)) {
            val delivery=Math.floorMod(minute+person.offset+person.id.toInt(),90)
            return if (person.id%5L==0L && delivery<25) Goal(person.delivery,false)
                else Goal(work.door,true)
        }
        if (person.nightShift && minute < 16*60) return Goal(person.home,true)
        if (!person.nightShift && work.kind.opens >= 12 && minute < work.kind.opens*60)
            return Goal(person.home,true)
        return when {
            minute < 5*60 || minute >= 22*60 -> Goal(person.home,true)
            minute < 8*60 -> {
                when (Math.floorMod(minute+person.id.toInt(),100)) {
                    in 0..17 -> Goal(if (minute<6*60) person.delivery else person.workPoint,false)
                    else -> walkOrWork()
                }
            }
            minute < 17*60 -> {
                val street=person.street
                val visit=person.visit
                val shopping=Math.floorMod(minute+person.offset+(person.id*37%240).toInt(),240)
                if (visit!=null && shopping<140) {
                    val approach=(hypot(person.workPoint.x-visit.counter.x,person.workPoint.z-visit.counter.z)/1.45f).toInt()+4
                    val entry=approach+(hypot(visit.counter.x-visit.door.x,visit.counter.z-visit.door.z)/1.45f).toInt()+7
                    val back=entry+(hypot(visit.door.x-person.workPoint.x,visit.door.z-person.workPoint.z)/1.45f).toInt()+4
                    return when {
                        shopping<10 -> Goal(person.workPoint,false)
                        shopping<10+approach+4 -> Goal(visit.counter,false,visit.lookAt)
                        shopping<10+entry+4 -> Goal(visit.door,true)
                        shopping<10+back+4 -> Goal(person.workPoint,false)
                        else -> if (street!=null) sidewalkGoal(person,street,clockMinute+person.offset,fraction) else Goal(person.workPoint,false)
                    }
                }
                val workPeriod=Math.floorMod(minute+person.id.toInt()*13,120)
                if (workPeriod<18) Goal(person.workPoint,false) else walkOrWork()
            }
            else -> when (Math.floorMod(minute+person.id.toInt()*11,100)) {
                in 0..9 -> Goal(person.waiting,false)
                else -> walkOrWork()
            }
        }
    }
}
