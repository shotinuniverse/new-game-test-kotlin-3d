package game.shared

import kotlin.test.*

class CityPopulationTest {
    @Test fun populationAndHours() {
        val people=CityPopulation.people
        assertEquals(5000,people.size)
        assertEquals(people.size,people.map { it.id }.toSet().size)
        assertTrue(people.map { it.home }.distinct().size>=100)
        assertTrue(people.map { CityKeyForTest(it.home.x,it.home.z) }.distinct().size>=20)
        val streetWorkers=people.filter { it.street!=null }
        val areas=streetWorkers.groupingBy { it.street!!.area }.eachCount()
        println("Pedestrian areas: $areas")
        assertTrue(areas.getOrDefault(CityPopulation.WalkArea.MAIN,0)>areas.getOrDefault(CityPopulation.WalkArea.SECONDARY,0))
        assertTrue(areas.getOrDefault(CityPopulation.WalkArea.PLAZA,0)>=100)
        println("Residents with sidewalk routes: ${streetWorkers.size}")
        assertTrue(streetWorkers.size>=500)
        for (p in streetWorkers) {
            val walk=checkNotNull(p.street)
            assertTrue(CityRoutes.clearLine(walk.a,walk.b))
            if (p.commutes) {
                assertTrue(CityRoutes.clearLine(p.workPoint,walk.a))
                assertTrue(CityRoutes.clearLine(p.workPoint,walk.b))
            }
        }
        assertTrue(people.groupBy { it.work.id }.values.all { it.size<=30 })
        for (p in people) {
            assertTrue(CityDecor.canStand(p.home.x,p.home.z),"home ${p.id}")
            for (minute in listOf(120,300,420,780,1080,1200,1380)) {
                val goal=CityPopulation.goal(p,minute*1000L,false)
                assertTrue(CityDecor.canStand(goal.point.x,goal.point.z),"goal ${p.id} $minute $goal street=${p.street} waiting=${p.waiting}")
            }
        }
        fun visible(hour: Int): Int {
            val sim=CityResidents(forceDay=false)
            sim.update(0, hour*3600.0/60,0f,emptyList())
            return sim.snapshots().count { it.type==WorldRules.TOWN_RESIDENT_TYPE }
        }
        val day=visible(13)
        val night=visible(2)
        assertTrue(day>CityPopulation.COUNT/2)
        assertTrue(night<=day/4,"day=$day night=$night")
    }

    private fun CityKeyForTest(x: Float,z: Float) =
        kotlin.math.floor(x/128f).toInt() to kotlin.math.floor(z/128f).toInt()

    @Test fun observerReceivesOnlyNearbyResidents() {
        val sim=CityResidents()
        sim.update(0,780.0,0f,emptyList())
        val all=sim.snapshots()
        val origin=CityPopulation.people.first().home
        val nearby=sim.snapshots(origin)
        assertTrue(nearby.size<all.size)
        assertTrue(nearby.all { kotlin.math.hypot(it.x-origin.x,it.z-origin.z)<=CityInterest.SNAPSHOT+.001f })
    }

    @Test fun civiliansKeepPersonalSpaceAndWalk() {
        val sim=CityResidents()
        fun civilians() = sim.snapshots().filter { it.type==WorldRules.TOWN_RESIDENT_TYPE }
        sim.update(0,780.0,0f,emptyList())
        val initial=civilians().associateBy { it.id }
        repeat(200) { tick ->
            sim.update((tick+1)*100_000_000L,780.0+(tick+1)*.1,.1f,emptyList())
            val current=civilians()
            if (tick%20==0) {
                val cells=mutableMapOf<Pair<Int,Int>,MutableList<EntitySnapshot>>()
                for (a in current) {
                    val x=kotlin.math.floor(a.x/2).toInt(); val z=kotlin.math.floor(a.z/2).toInt()
                    for (j in z-1..z+1) for (i in x-1..x+1) for (b in cells[i to j].orEmpty())
                        assertTrue(kotlin.math.hypot(a.x-b.x,a.z-b.z)>=.849f,"Overlapping ${a.id} and ${b.id}")
                    cells.getOrPut(x to z) { mutableListOf() }.add(a)
                }
            }
        }
        val moved=civilians().count { p -> initial[p.id]?.let {
            kotlin.math.hypot(p.x-it.x,p.z-it.z)>1f
        } == true }
        assertTrue(moved>100,"Only $moved civilians moved")
    }

    @Test fun visitorsApproachEnterAndLeave() {
        val people=CityPopulation.people
        val fixedDoors=CityPlaces.all.map { it.door }.toSet()
        assertTrue(people.count { it.visit?.door in fixedDoors }>=20)
        val person=people.first {
            !it.nightShift && it.visit!=null &&
                kotlin.math.hypot(it.workPoint.x-it.visit.counter.x,it.workPoint.z-it.visit.counter.z)<12f
        }
        val visit=checkNotNull(person.visit)
        val base=600+Math.floorMod(-(600+2*person.offset+(person.id*37%240).toInt()),240)
        assertTrue((0..139).any { CityPopulation.goal(person,(base+it)*1000L,false).lookAt==visit.lookAt })
        val sim=CityResidents(forceDay=false,population=listOf(person))
        var counterSeen=false
        var insideAfterCounter=false
        var returned=false
        for (elapsed in 0..240 step 2) {
            val t=base+elapsed
            sim.update(elapsed*1_000_000_000L,t.toDouble(),2f,emptyList())
            val state=sim.snapshots().firstOrNull { it.id==person.id }
            if (state!=null && kotlin.math.hypot(state.x-visit.counter.x,state.z-visit.counter.z)<.75f)
                counterSeen=true
            if (counterSeen && state==null) insideAfterCounter=true
            if (insideAfterCounter && state!=null) returned=true
        }
        assertTrue(counterSeen && insideAfterCounter && returned)
    }

    @Test fun patrolsAndAnimals() {
        val guards=CityRoutes.guards
        assertEquals(24,guards.size)
        for (route in guards) {
            assertTrue(route.distance>0f)
            for (t in 0..60) {
                val p=route.sample(t.toDouble()).first
                assertTrue(CityDecor.canStand(p.x,p.z),"patrol $p")
            }
        }
        for ((outgoing,incoming) in guards.chunked(2)) {
            val handoff=2.0*(outgoing.distance/outgoing.speed+8.0)-outgoing.phase
            val a=outgoing.sample(handoff-.01).first
            val b=incoming.sample(handoff+.01).first
            assertTrue(kotlin.math.hypot(a.x-b.x,a.z-b.z)<.1f)
        }
        val animals=CityAnimals.snapshots(123.0)
        assertEquals(animals.size,animals.map { it.id }.toSet().size)
        assertTrue(animals.map { it.type }.containsAll(listOf(
            WorldRules.CAT_TYPE,WorldRules.DOG_TYPE,WorldRules.CHICKEN_TYPE)))
    }

    @Test fun residentsLeaveThroughTheirDoorAndResumeOnFoot() {
        val sim=CityResidents()
        sim.update(0, 4*3600.0,0f,emptyList())
        val before=sim.snapshots().filter { it.type==WorldRules.TOWN_RESIDENT_TYPE }.associateBy { it.id }
        sim.update(100_000_000L, 6*3600.0,.1f,emptyList())
        val after=sim.snapshots().filter { it.type==WorldRules.TOWN_RESIDENT_TYPE }
        assertTrue(after.isNotEmpty())
        for (p in after) {
            val old=before[p.id] ?: continue
            assertTrue(kotlin.math.hypot(p.x-old.x,p.z-old.z)<=.151f)
        }
    }

    @Test fun homesCanReachWorkplaces() {
        val lengths=CityPopulation.people.distinctBy { it.home to it.work.door }.map { person ->
            val path=CityRoutes.path(person.home,person.work.door)
            assertTrue(path.isNotEmpty(),"No route for ${person.id}")
            path.zipWithNext().sumOf { (a,b) -> kotlin.math.hypot(a.x-b.x,a.z-b.z).toDouble() }
        }
        println("City commute metres: max=${lengths.maxOrNull()} mean=${lengths.average()}")
    }

    @Test fun dayAndNightAfterWalking() {
        val sim=CityResidents(forceDay=false,population=CityPopulation.people.filterIndexed { i,_ -> i%5==0 })
        val route=CityRoutes.path(CityPlaces.all.first { it.kind==CityPlaces.Kind.FISH }.door,
            CityPlaces.all.first { it.kind==CityPlaces.Kind.TOWN_HALL }.door)
        assertTrue(route.size>=2)
        fun nearRoute(p: EntitySnapshot) = route.zipWithNext().any { (a,b) ->
            val dx=b.x-a.x
            val dz=b.z-a.z
            val t=(((p.x-a.x)*dx+(p.z-a.z)*dz)/(dx*dx+dz*dz).coerceAtLeast(.001f)).coerceIn(0f,1f)
            kotlin.math.hypot(p.x-a.x-t*dx,p.z-a.z-t*dz)<12f
        }
        var day=0
        var night=0
        var dayPopulation=0
        var nightPopulation=0
        for (second in 0..1560 step 15) {
            sim.update(second*1_000_000_000L,second.toDouble(),15f,emptyList())
            if (second==780 || second==1560) {
                val snapshots=sim.snapshots().filter { it.type==WorldRules.TOWN_RESIDENT_TYPE }
                if (second==780) dayPopulation=snapshots.size else nightPopulation=snapshots.size
                if (second==780) {
                    val onStreet=snapshots.count { npc ->
                        val index=(npc.id-CityPopulation.FIRST_ID).toInt()
                        val walk=CityPopulation.people[index].street
                        walk!=null && run {
                            val dx=walk.b.x-walk.a.x
                            val dz=walk.b.z-walk.a.z
                            val t=(((npc.x-walk.a.x)*dx+(npc.z-walk.a.z)*dz)/(dx*dx+dz*dz)).coerceIn(0f,1f)
                            kotlin.math.hypot(npc.x-walk.a.x-t*dx,npc.z-walk.a.z-t*dz)<3f
                        }
                    }
                    println("Daytime residents on sidewalks: $onStreet")
                    assertTrue(onStreet>=40)
                }
                val count=snapshots.count { nearRoute(it) }
                if (second==780) day=count else night=count
            }
        }
        assertTrue(day>0 && dayPopulation>nightPopulation*4,
            "route day=$day night=$night; city day=$dayPopulation night=$nightPopulation")
    }
}
