package game.shared

import kotlin.math.*
import kotlin.test.*

class CityCarriagesTest {
    @Test fun circuitFitsTheCompleteCombination() {
        val c=CityCarriages.circuit
        assertTrue(c.length>80f)
        assertEquals(2,c.stops.size)
        val market=CityPlaces.all.first { it.kind==CityPlaces.Kind.FISH }.door
        println("Market $market depot ${c.depot} route length ${c.length}")
        val first=c.at(c.stops[0].distance)
        println("Market stop gap ${hypot(first.x-market.x,first.z-market.z)} nearest street " +
            CityStreets.streets.flatMap { it.points }.minOf { hypot(it.x-market.x,it.z-market.z) })
        for (stop in c.stops) {
            val p=c.at(stop.distance)
            val nearest=CityPlaces.all.minByOrNull { hypot(it.door.x-p.x,it.door.z-p.z) }!!
            println("Carriage stop ${p.x},${p.z} nearest ${nearest.kind} ${hypot(nearest.door.x-p.x,nearest.door.z-p.z)}")
        }
        for (i in 0 until ceil(c.length).toInt()) {
            val p=c.pose(i.toFloat(),1f)
            assertTrue(CityCarriages.clear(p),"Blocked at $i")
            assertTrue(p.wheelAngle>=0f)
        }
        val a=c.at(0f); val b=c.at(c.length)
        assertTrue(hypot(a.x-b.x,a.z-b.z)<.02f)
    }

    @Test fun trafficStopsForPlayersAndResumes() {
        val traffic=CityCarriages.Traffic()
        val before=traffic.snapshots().first().vehicle!!
        val obstacle=CityPoint(before.horse.x,before.horse.z)
        repeat(15) { traffic.update(.1f,listOf(obstacle)) }
        val stopped=traffic.snapshots().first().vehicle!!
        assertEquals(0f,stopped.speed)
        assertEquals(before.horse,stopped.horse)
        repeat(20) { traffic.update(.1f) }
        val moving=traffic.snapshots().first().vehicle!!
        assertTrue(moving.wheelAngle>stopped.wheelAngle)
        assertTrue(moving.speed>0f)
    }

    @Test fun passengerCircuitFitsTheRoad() {
        val c=CityCarriages.coachCircuit
        assertTrue(c.length>80f)
        for (i in 0 until ceil(c.length).toInt())
            assertTrue(CityCarriages.clear(c.pose(i.toFloat(),1f)),"Coach blocked at $i")
    }

    @Test fun trafficCompletesStopsWithoutOverlapping() {
        val traffic=CityCarriages.Traffic()
        var stopped=false
        var moved=false
        var unloaded=false
        var reloaded=false
        val initial=traffic.snapshots().first().vehicle!!.wheelAngle
        repeat(12000) {
            traffic.update(.1f)
            val cars=traffic.snapshots().map { it.vehicle!! }
            if (cars.any { it.speed==0f }) stopped=true
            if (cars.first().cargo==0f) unloaded=true
            if (unloaded && cars.first().cargo==1f) reloaded=true
            if (cars.first().wheelAngle>initial+100f) moved=true
            assertTrue(hypot(cars[0].body.x-cars[1].body.x,cars[0].body.z-cars[1].body.z)>2f)
        }
        assertTrue(stopped)
        assertTrue(moved)
        assertTrue(unloaded)
        assertTrue(reloaded)
    }

    @Test fun courtyardAnimalsWalkAwayFromWheels() {
        val sim=CityAnimals.Simulation()
        sim.update(123.0,0f,emptyList())
        val before=sim.snapshots().first()
        val pose=CityCarriages.Pose(before.x,before.z,0f)
        sim.update(123.0,.1f,listOf(CityCarriages.VehiclePose(pose,pose,0f,1f)))
        val after=sim.snapshots().first()
        val distance=hypot(after.x-before.x,after.z-before.z)
        assertTrue(distance in .001f.. .251f,"Animal should walk away gradually: $distance")
    }
}
