package game.server

import game.shared.AnimalState
import game.shared.AnimalSystem
import game.shared.Terrain
import game.shared.TownWalkArea
import game.shared.WorldCollision
import game.shared.WorldRules
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlin.math.hypot
import kotlin.random.Random

class AnimalSystemTest {
    @Test
    fun `cat walks and sits within the town without entering obstacles`() {
        val animals = AnimalSystem(Random(42))
        val initial = animals.snapshots().single()
        var previous = initial
        var walked = false
        var sat = false
        var walkedAfterSitting = false
        repeat(6000) {
            animals.update(0.1f)
            val cat = animals.snapshots().single()
            assertEquals(WorldRules.CAT_TYPE, cat.type)
            assertTrue(TownWalkArea.contains(cat.x, cat.z))
            assertFalse(WorldCollision.blocked(cat.x, Terrain.walkingHeight(cat.x, cat.z), cat.z))
            val distance = hypot(cat.x - previous.x, cat.z - previous.z)
            assertTrue(distance <= 0.131f)
            if (cat.animalState == AnimalState.SIT) {
                sat = true
                if (previous.animalState == AnimalState.SIT) assertEquals(0f, distance)
            }
            if (distance > 0.0001f) {
                walked = true
                if (sat) walkedAfterSitting = true
            }
            previous = cat
        }
        assertTrue(walked && sat && walkedAfterSitting)
    }
}
