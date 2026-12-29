package game.client

import game.shared.*
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertTrue

class CityResidentsMotionTest {
    @Test fun citySnapshotsMoveRenderedResidents() {
        val sim=CityResidents()
        val view=Residents().apply { cityWorld=true }
        var time=780.0
        sim.update(0,time,0f,emptyList())
        view.applyCivilians(sim.snapshots())
        view.update(time)
        val initial=view.people.take(CityPopulation.COUNT).map { if (it.receivedPosition) it.pos.x to it.pos.z else null }
        val updateMs=mutableListOf<Double>()
        repeat(50) { tick ->
            time=780.0+(tick+1)*.1
            val start=System.nanoTime()
            sim.update((tick+1)*100_000_000L,time,.1f,emptyList())
            updateMs.add((System.nanoTime()-start)/1_000_000.0)
            view.applyCivilians(sim.snapshots())
            view.update(time)
        }
        val moved=view.people.take(CityPopulation.COUNT).withIndex().count { (i,p) ->
            initial[i]?.let { hypot(p.pos.x-it.first,p.pos.z-it.second)>1f }==true && p.walking
        }
        updateMs.sort()
        println("5000 residents simulation ms p50=${updateMs[25]} p95=${updateMs[47]}")
        println("Rendered residents moving after 5s=$moved")
        assertTrue(moved>500,"Only $moved rendered residents moved")
    }
}
