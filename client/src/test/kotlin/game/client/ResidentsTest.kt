package game.client

import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.test.*

class ResidentsTest {
    @Test fun onlineGuardReactsToNearbyShot() {
        val city = Residents()
        city.applyGuards(listOf(game.shared.EntitySnapshot(
            2100, -4f, 0f, 30f, 0f, game.shared.WorldRules.CITY_GUARD_TYPE, 0, 3,
        )), seconds = 100.0)
        city.reactToShot(100.0, -4f, 0f, 29f)
        city.update(100.1)
        assertEquals("Выстрел! Прекратить стрельбу!", city.people.first { it.guard }.speaking)
        city.update(105.1)
        assertNull(city.people.first { it.guard }.speaking)
    }

    @Test fun dailyRound() {
        val city = Residents()
        for (tick in 0..1440) {
            city.update(tick/20.0)
            for (p in city.people) {
                assertFalse(WorldCollision.blocked(p.pos.x,0f,p.pos.z), "$tick ${p.name} ${p.pos}")
            }
        }
        assertEquals(30f,city.people.first().pos.z)
        city.update(11.0)
        assertNotNull(city.people[0].speaking)
        city.update(15.0)
        assertNotNull(city.people[1].speaking)
        val citizen = assertNotNull(city.nearest(Vector3f(-1f,0f,35f)))
        assertNotEquals(citizen.reply(),citizen.reply())
        city.update(50.0)
        val customer = city.people.first().pos
        assertTrue(WorldCollision.Building.SHOP.inside(customer.x,customer.z))
    }
}
