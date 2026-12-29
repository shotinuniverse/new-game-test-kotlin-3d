package game.server

import game.shared.CityBuildings
import game.shared.ShotPoint
import kotlin.math.hypot
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CityResidentsTest {
    @Test fun `residents flee and return without crossing buildings`() {
        val town = TownResidents(cityWorld = true)
        val start = 1_800_000_000.0
        val now = 10_000_000_000L
        town.update(now,start,0f,emptyList())
        val original = town.snapshots().first()
        town.shot(ShotPoint(original.x,original.y,original.z),now)
        var previous = original
        var moved = false
        repeat(35) { tick ->
            town.update(now+(tick+1)*100_000_000L,start+(tick+1)*.1,.1f,emptyList())
            val current = town.snapshots().first()
            assertTrue(CityBuildings.canStand(current.x,current.z))
            assertTrue(hypot(current.x-previous.x,current.z-previous.z) < .5f)
            moved = moved || hypot(current.x-original.x,current.z-original.z) > 1f
            previous = current
        }
        assertTrue(moved)
        repeat(200) { tick ->
            town.update(now+(36+tick)*100_000_000L,start+(36+tick)*.1,.1f,emptyList())
        }
        assertFalse(town.snapshots().first().windup)
    }
}
