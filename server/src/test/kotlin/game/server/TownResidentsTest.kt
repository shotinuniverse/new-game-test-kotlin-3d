package game.server

import game.shared.ShotPoint
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

class TownResidentsTest {
    @Test fun `weapon and shot produce world state and same snapshots for all observers`() {
        val residents = TownResidents()
        var now = 1_000_000_000L
        residents.update(now, 0.0, 0f, emptyList())
        val before = residents.snapshots().first()
        val threat = ShotPoint(before.x-2f,before.y,before.z)
        now += 100_000_000L
        residents.update(now,0.1,0.1f,listOf(threat))
        val fleeing = residents.snapshots().first()
        assertTrue(fleeing.windup)
        assertEquals(1,fleeing.maxHp)
        assertTrue(fleeing.x > before.x)
        residents.update(now,0.1,0f,listOf(threat))
        assertEquals(fleeing,residents.snapshots().first(), "Repeated snapshots must not cancel the run animation")
        residents.shot(ShotPoint(fleeing.x-1f,fleeing.y,fleeing.z),now)
        assertEquals(2,residents.snapshots().first().maxHp)
        now += 5_100_000_000L
        residents.update(now,5.2,0.1f,emptyList())
        assertFalse(residents.snapshots().first().windup)
    }
}
