package game.client

import org.joml.Vector3f
import kotlin.test.*

class WeaponReactionTest {
    @Test fun villagersReactToWeaponWithCooldownAndToShots() {
        val residents = Residents()
        residents.update(10.0)
        val citizen = residents.people.first()
        val place = Vector3f(citizen.pos)
        residents.reactToWeapon(10.0,place,true)
        val expiry = citizen.alarmUntil
        assertTrue(expiry > 10.0)
        residents.reactToWeapon(11.0,place,true)
        assertEquals(expiry,citizen.alarmUntil)
        residents.reactToShot(15.0,place.x,place.y,place.z)
        assertEquals("Выстрел! Берегитесь!",citizen.alarmText)
        assertEquals(20.0,citizen.alarmUntil)
        residents.reactToShot(16.0,place.x,place.y,place.z)
        assertEquals(20.0,citizen.alarmUntil)
    }
}
