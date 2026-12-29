package game.shared

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CityInterestTest {
    @Test fun checksUnionOfPlayersAndNegativeCoordinates() {
        val players=listOf(CityPoint(-300f,0f),CityPoint(300f,0f))
        assertTrue(CityInterest.near(-310f,0f,players,CityInterest.ACTIVATE))
        assertTrue(CityInterest.near(490f,0f,players,CityInterest.SNAPSHOT))
        assertFalse(CityInterest.near(0f,0f,players,CityInterest.ACTIVATE))
        assertFalse(CityInterest.near(0f,0f,emptyList(),CityInterest.RELEASE))
        assertTrue(CityInterest.RELEASE>CityInterest.ACTIVATE)
        assertTrue(CityInterest.ACTIVATE>CityInterest.SNAPSHOT)
    }

    @Test fun residentsActivateBeforeEnteringSnapshotRange() {
        val people=CityPopulation.people.take(3)
        val sim=CityResidents(population=people)
        val time=780.0
        val point=CityPopulation.goal(people.first(),780000L).point
        sim.update(0,time,0f,emptyList(),emptyList())
        assertTrue(sim.snapshots(point).none { it.id==people.first().id })
        sim.update(100_000_000L,time,.1f,emptyList(),listOf(point))
        assertTrue(sim.snapshots(point).any { it.id==people.first().id })
        sim.update(200_000_000L,time,.1f,emptyList(),emptyList())
        assertTrue(sim.snapshots(point).none { it.id==people.first().id })
    }
}
