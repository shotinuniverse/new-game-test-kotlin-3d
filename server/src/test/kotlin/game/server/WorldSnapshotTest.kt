package game.server

import game.shared.CombatKind
import game.shared.AnimalSystem
import game.shared.CreepCamp
import game.shared.Flintlock
import game.shared.HorseRules
import game.shared.Weapon
import game.shared.WorldRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WorldSnapshotTest : GameExchangeFixture() {
    @Test
    fun `same tick preserves world order and keeps inventory and events personal`() {
        val first = joinWithProgress(hp = 45, gold = 100)
        val second = joinWithProgress()
        enterShop(first)
        val (own, other) = world.locked {
            val potion = (world.buy(first, 3) as GameWorld.Outcome.Ok).snapshot.inventory.single()
            world.use(first, potion.invId)
            world.equip(first, Weapon.PISTOL)
            clock.addAndGet(1_000_000_000L)
            world.fire(first, 0f)
            world.buy(first, 6)
            world.reload(first)
            world.snapshot(first) to world.snapshot(second)
        }

        assertEquals(first, own.selfId)
        assertEquals(second, other.selfId)
        assertEquals(listOf(first, second), own.players.map { it.id })
        assertEquals(own.players, other.players)
        val entityIds = (CreepCamp.slots + Flintlock.bandit).map { it.id } +
            listOf(2100L, 2101L) + TownResidents().snapshots().map { it.id } + AnimalSystem().snapshots().map { it.id }
        assertEquals(entityIds, own.entities.map { it.id })
        assertEquals(own.entities.map { it.id }, other.entities.map { it.id })
        assertEquals(
            own.entities.filterNot { it.type == WorldRules.CITY_GUARD_TYPE },
            other.entities.filterNot { it.type == WorldRules.CITY_GUARD_TYPE },
        )
        assertEquals(HorseRules.spawns.map { it.id }, own.horses.map { it.id })
        assertEquals(own.horses, other.horses)
        assertEquals(own.projectiles, other.projectiles)
        assertEquals(own.chests, other.chests)
        assertEquals(own.worldTimeMillis, other.worldTimeMillis)
        assertEquals(own.combatStream, other.combatStream)
        assertTrue(own.players.first().reloadSeconds > 0f)
        assertTrue(own.inventory.isNotEmpty())
        assertTrue(other.inventory.isEmpty())
        assertTrue(own.combat.any { it.kind == CombatKind.HEAL })
        assertTrue(other.combat.isEmpty())
    }

    @Test
    fun `separate worlds have independent players and combat streams`() {
        val first = joinWithProgress()
        val otherWorld = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(), objects)
        val joined = world.locked { world.snapshot(first) }
        val empty = otherWorld.locked { otherWorld.snapshot(first) }

        assertEquals(listOf(first), joined.players.map { it.id })
        assertTrue(empty.players.isEmpty())
        assertNotEquals(joined.combatStream, empty.combatStream)
    }
}
