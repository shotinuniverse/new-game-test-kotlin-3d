package game.client

import game.shared.CreepCamp
import game.shared.WorldCollision
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CreepCampTest {
    @Test
    fun `offline creeps return to their own unobstructed slots`() {
        assertEquals(3, CreepCamp.slots.size)
        for (slot in CreepCamp.slots) {
            assertFalse(WorldCollision.blocked(slot.x, 0f, slot.z))
            val creep = CombatEntity()
            creep.spawn(slot)
            creep.position.zero()
            creep.isDead = true
            creep.hp = 0
            creep.update(20f)
            assertFalse(creep.isDead)
            assertEquals(slot.x, creep.position.x)
            assertEquals(slot.z, creep.position.z)
            assertEquals(80, creep.hp)
        }
    }
}
