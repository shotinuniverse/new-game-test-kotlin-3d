package game.shared

import kotlin.test.*
import kotlin.math.*

class CityDecorTest {
    @Test fun placesAndFurniture() {
        val places=CityPlaces.all
        assertEquals(CityPlaces.Kind.entries.toSet(),places.map { it.kind }.toSet())
        assertEquals(places.size,places.map { it.id }.toSet().size)
        for (p in places) for (point in listOf(p.door,p.work,p.waiting,p.delivery))
            assertTrue(CityBuildings.canStand(point.x,point.z,.3f),"${p.kind} $point")
        val props=buildList {
            for (z in -15..20) for (x in -25..25) addAll(CityDecor.inChunk(x,z))
        }
        assertTrue(props.size>100)
        assertEquals(props.size,props.map { it.id }.toSet().size)
        for (kind in CityDecor.Kind.entries) assertTrue(props.any { it.kind==kind },"Missing $kind")
        for (p in props) {
            assertTrue(CityBuildings.canStand(p.x,p.z,p.kind.radius+.15f),"${p.kind} $p")
            assertTrue(CityDecor.blocked(p.x,p.z,.3f))
        }
        val centers=CityStreets.yards.map { path ->
            CityPoint(path.map { it.x }.average().toFloat(),path.map { it.z }.average().toFloat())
        }
        val wells=props.filter { it.kind==CityDecor.Kind.WELL }
        assertTrue(wells.size>=20)
        assertTrue(wells.all { well -> centers.any { hypot(it.x-well.x,it.z-well.z)<=10.1f } })
        println("City places=${places.size} props=${props.size} kinds=${props.groupingBy { it.kind }.eachCount()}")
    }
}
