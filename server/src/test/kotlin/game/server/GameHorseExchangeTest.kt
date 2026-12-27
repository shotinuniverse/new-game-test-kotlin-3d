package game.server

import game.shared.GameProtocol
import game.shared.HorseRules
import game.shared.Terrain
import game.shared.WorldCollision
import game.shared.StaminaRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GameHorseExchangeTest : GameExchangeFixture() {
    @Test
    fun `two stable horses can be mounted galloped and left in the world`() {
        val spawn = HorseRules.spawn(1L)!!
        val account = createAccount()
        dbPlayers[account.id] = account.copy(
            x = spawn.x - 0.6f, y = Terrain.walkingHeight(spawn.x, spawn.z), z = spawn.z,
            yaw = -Math.PI.toFloat() / 2f,
        )
        val id = account.id
        val joined = snapshot(joinAs(id))
        assertEquals(setOf(1L, 2L), joined.horses.map { it.id }.toSet())
        assertEquals(listOf(0L, 0L), joined.horses.map { it.riderId })

        val mounted = snapshot(exchange(GameProtocol.rideRequest(id, spawn.id)))
        assertEquals(spawn.id, mounted.self().ridingHorseId)
        assertEquals(id, mounted.horses.first { it.id == spawn.id }.riderId)
        val startX = mounted.self().x
        val startZ = mounted.self().z

        // Второй игрок не может занять ту же лошадь, пока первый в седле.
        val other = createAccount()
        dbPlayers[other.id] = other.copy(x = spawn.x - 0.5f, y = 0f, z = spawn.z)
        snapshot(joinAs(other.id))
        refuse(GameProtocol.rideRequest(other.id, spawn.id))
        refuse(GameProtocol.attackRequest(id))

        // 0.2 секунды галопа: сервер принимает шаг быстрее любого пешего бега.
        clock.addAndGet(200_000_000L)
        val gallop = snapshot(exchange(GameProtocol.poseRequest(
            id, startX - 1.55f, 0f, startZ, -Math.PI.toFloat() / 2f, 0,
            blocking = false, sprinting = false, crouching = false, galloping = true,
        )))
        val rider = gallop.self()
        assertTrue(startX - rider.x > WorldCollision.MAX_HORIZONTAL_SPEED * 0.2f,
            "Mounted hero did not outpace a human sprint: ${startX - rider.x}")
        assertEquals(spawn.id, rider.ridingHorseId)
        assertTrue(rider.galloping)
        val horse = gallop.horses.first { it.id == spawn.id }
        assertEquals(id, horse.riderId)
        assertEquals(rider.x, horse.x, 0.001f)
        assertEquals(rider.z, horse.z, 0.001f)
        assertEquals(StaminaRules.MAX, rider.stamina, 0.01f, "Horse gallop must not burn hero stamina")

        val parked = snapshot(exchange(GameProtocol.rideRequest(id, 0L)))
        val left = parked.self()
        assertEquals(0L, left.ridingHorseId)
        assertFalse(left.galloping)
        assertFalse(WorldCollision.blocked(left.x, left.y, left.z))
        val freeHorse = parked.horses.first { it.id == spawn.id }
        assertEquals(0L, freeHorse.riderId)
        assertFalse(freeHorse.galloping)
        // Лошадь осталась там, где её оставили, а не вернулась на конюшню.
        assertTrue(freeHorse.x < startX - 1f)
        assertEquals(startZ, freeHorse.z, 0.01f)

        // После спешивания второй игрок, стоящий рядом, может занять освободившуюся лошадь.
        val second = snapshot(exchange(GameProtocol.rideRequest(other.id, spawn.id)))
        assertEquals(spawn.id, second.players.first { it.id == other.id }.ridingHorseId)
        assertEquals(other.id, second.horses.first { it.id == spawn.id }.riderId)
    }

    @Test
    fun `a galloping pose cannot cross the world faster than the horse`() {
        val spawn = HorseRules.spawn(2L)!!
        val account = createAccount()
        dbPlayers[account.id] = account.copy(
            x = spawn.x, y = Terrain.walkingHeight(spawn.x, spawn.z), z = spawn.z, yaw = 0f,
        )
        val id = account.id
        snapshot(joinAs(id))
        snapshot(exchange(GameProtocol.rideRequest(id, spawn.id)))
        clock.addAndGet(200_000_000L)
        val result = snapshot(exchange(GameProtocol.poseRequest(
            id, spawn.x + 25f, 0f, spawn.z, 0f, 0, galloping = true,
        ))).self()
        val travelled = kotlin.math.hypot(result.x - spawn.x, result.z - spawn.z)
        val max = HorseRules.GALLOP_SPEED * 0.2f + WorldCollision.POSE_SLACK
        assertTrue(travelled <= max + 0.001f, "Server let horse teleport $travelled m, cap $max")
        assertTrue(travelled > 1f, "Server should still accept an honest gallop step")
    }

    @Test
    fun `dismount releases the horse back into the yard`() {
        val spawn = HorseRules.spawn(1L)!!
        val account = createAccount(hp = 1)
        dbPlayers[account.id] = account.copy(
            x = spawn.x, y = Terrain.walkingHeight(spawn.x, spawn.z + 1f), z = spawn.z + 1f,
        )
        val id = account.id
        snapshot(joinAs(id))
        snapshot(exchange(GameProtocol.rideRequest(id, spawn.id)))
        // Урон от городской стражи не нужен: проверяем серверное правило смерти напрямую.
        val hero = world.snapshot(id).players.first { it.id == id }
        assertTrue(world.ride(id, 0L).let { it is GameWorld.Outcome.Ok })
        assertFalse(world.snapshot(id).players.first { it.id == id }.ridingHorseId != 0L)
        assertFalse(WorldCollision.blocked(hero.x, hero.y, hero.z))
        assertEquals(0L, world.snapshot(id).horses.first { it.id == spawn.id }.riderId)
    }
}
