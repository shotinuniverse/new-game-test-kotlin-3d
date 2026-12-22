package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResidentsFleeTest {
    @Test
    fun `civilians flee weapons and shots then return without teleporting`() {
        val residents = Residents()
        residents.update(1000.0)
        val civilian = residents.people.first()
        val point = (-8..8).flatMap { x -> (25..45).map { z -> x.toFloat() to z.toFloat() } }
            .first { (x,z) -> !WorldCollision.blocked(x, Terrain.walkingHeight(x,z), z) &&
                !WorldCollision.blocked(x+0.4f, Terrain.walkingHeight(x+0.4f,z), z) }
        civilian.pos.set(point.first, Terrain.walkingHeight(point.first,point.second), point.second)
        val threat = Vector3f(civilian.pos).add(-2f,0f,0f)
        val before = Vector3f(civilian.pos)
        residents.update(1000.1, armedPlayers = listOf(threat))
        assertTrue(civilian.fleeing)
        assertTrue(civilian.pos.distanceSquared(threat) > before.distanceSquared(threat))
        assertFalse(WorldCollision.blocked(civilian.pos.x,civilian.pos.y,civilian.pos.z))
        assertFalse(residents.people.last().fleeing)

        val beforeReturn = Vector3f(civilian.pos)
        residents.update(1003.2)
        assertFalse(civilian.fleeing)
        assertTrue(hypot(civilian.pos.x-beforeReturn.x,civilian.pos.z-beforeReturn.z) <= 0.251f)

        residents.reactToShot(1003.3, civilian.pos.x-1f,civilian.pos.y,civilian.pos.z)
        residents.update(1003.4)
        assertTrue(civilian.fleeing)
        assertTrue(civilian.alarmText.contains("Выстрел"))
    }
}
