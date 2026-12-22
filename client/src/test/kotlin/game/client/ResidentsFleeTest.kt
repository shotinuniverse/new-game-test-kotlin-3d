package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import game.shared.EntitySnapshot
import org.joml.Vector3f
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResidentsFleeTest {
    @Test
    fun `online civilian follows server state rather than local weapon observations`() {
        val residents = Residents()
        val state = EntitySnapshot(2200, 0f, Terrain.walkingHeight(0f,30f), 30f, 0f,
            "town_resident", 0, 0)
        residents.applyCivilians(listOf(state))
        residents.update(1000.0, armedPlayers = listOf(Vector3f(-1f,state.y,30f)))
        residents.update(1000.1, armedPlayers = listOf(Vector3f(-1f,state.y,30f)))
        assertFalse(residents.people.first().fleeing)
        assertTrue(residents.people.first().pos.distanceSquared(state.x,state.y,state.z) < 0.0001f)
        residents.applyCivilians(listOf(state.copy(x = 1f, hp = 1, maxHp = 1, windup = true)))
        residents.update(1000.2)
        assertTrue(residents.people.first().fleeing)
        assertTrue(residents.people.first().pos.x in 0f..1f)
    }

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
