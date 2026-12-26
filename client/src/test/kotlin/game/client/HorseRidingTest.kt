package game.client

import game.shared.HorseRules
import game.shared.PlayerSnapshot
import game.shared.Terrain
import game.shared.WorldCollision
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HorseRidingTest {
    private val dt = 1f / 60f

    private fun mountedAt(x: Float, z: Float, yaw: Float = 0f): Player = Player().apply {
        initializeLocal(PlayerSnapshot(1L, x, Terrain.walkingHeight(x, z), z, yaw, ridingHorseId = 1L))
        onGround = true
    }

    @Test
    fun `trot is faster than walking and shift raises a real gallop`() {
        val player = mountedAt(0f, 36f)
        repeat(90) { player.update(dt, PlayerInput(forward = true), emptyList()) }
        val trot = player.riddenSpeed()
        assertTrue(trot > WorldCollision.WALK_SPEED * 1.8f, "Trot $trot should beat walking comfortably")
        assertEquals(HorseRules.TROT_SPEED, trot, 0.05f)
        assertFalse(player.gallopingNow)

        val staminaBefore = player.stamina
        repeat(90) { player.update(dt, PlayerInput(forward = true, sprint = true), emptyList()) }
        assertEquals(HorseRules.GALLOP_SPEED, player.riddenSpeed(), 0.05f)
        assertTrue(player.gallopingNow, "Holding shift at speed should be a gallop")
        assertTrue(player.position.z < 21f, "Gallop should cover ground quickly, z=${player.position.z}")
        assertEquals(staminaBefore, player.stamina, 0.01f, "The horse gallops, not the hero's stamina")
    }

    @Test
    fun `a and d turn the horse and releasing forward slows it`() {
        val player = mountedAt(0f, 36f)
        repeat(30) { player.update(dt, PlayerInput(right = true), emptyList()) }
        assertTrue(player.yaw < 0f, "A should turn left (negative yaw), got ${player.yaw}")
        val turned = player.yaw
        repeat(30) { player.update(dt, PlayerInput(left = true), emptyList()) }
        assertTrue(player.yaw > turned, "D should turn back to the right")
        repeat(90) { player.update(dt, PlayerInput(forward = true, sprint = true), emptyList()) }
        assertTrue(player.riddenSpeed() > 1f)
        repeat(120) { player.update(dt, PlayerInput(), emptyList()) }
        assertEquals(0f, player.riddenSpeed(), 0.001f)
        assertFalse(player.gallopingNow)
    }

    @Test
    fun `mounted jump clears the height of an paddock fence and lands`() {
        val player = mountedAt(0f, 36f)
        player.queueJump()
        player.update(dt, PlayerInput(), emptyList())
        assertTrue(player.position.y > 0f && player.velocity.y > 0f)
        var highest = 0f
        var frames = 0
        while ((!player.isOnGround() || frames < 2) && frames < 180) {
            player.update(dt, PlayerInput(), emptyList())
            highest = maxOf(highest, player.position.y)
            frames++
        }
        assertTrue(highest > 1.6f, "Horse jump apex was only $highest")
        assertTrue(highest > 1.12f, "A horse must be able to clear the paddock rails")
        assertTrue(player.isOnGround(), "Horse did not land")
        assertEquals(Terrain.walkingHeight(player.position.x, player.position.z), player.position.y, 0.02f)
    }

    @Test
    fun `mount and dismount locally put the hero on a free side and allow remounting`() {
        val player = Player()
        // Подходим к северному загону с дороги, через открытую калитку.
        player.position.set(6.7f, 0f, 11.3f)
        player.onGround = true
        val horses = StableHorses()
        val horse = horses.nearestMountable(player.position)
        assertNotNull(horse)
        assertEquals("Буран", horse.name)
        horses.mountLocal(horse, player)
        assertEquals(horse.id, player.ridingHorseId)
        val startX = player.position.x
        val startZ = player.position.z
        repeat(45) { player.update(dt, PlayerInput(forward = true), emptyList()) }
        assertTrue(kotlin.math.hypot(player.position.x - startX, player.position.z - startZ) > 1f,
            "Horse should carry the rider away from the paddock gate")
        horses.syncOwnRider(player.ridingHorseId, player)

        val left = horses.dismountLocal(player)
        assertNotNull(left)
        assertEquals(0L, player.ridingHorseId)
        assertEquals(0L, left.riderId)
        assertFalse(WorldCollision.blocked(player.position.x, player.position.y, player.position.z))
        val distance = kotlin.math.hypot(player.position.x - left.x, player.position.z - left.z)
        assertTrue(distance in 0.9f..1.5f, "Dismount should be beside the horse, distance $distance")
        val again = horses.nearestMountable(player.position)
        assertEquals(left.id, again?.id, "The hero should be able to climb back into the saddle")
    }

    @Test
    fun `server snapshot mount and dismount updates the local rider`() {
        val player = Player()
        val spawn = HorseRules.spawn(1L)!!
        player.initializeLocal(PlayerSnapshot(1L, spawn.x, 0f, spawn.z, spawn.yaw))
        player.applyServerState(PlayerSnapshot(1L, spawn.x, 0f, spawn.z, spawn.yaw, ridingHorseId = 1L))
        assertEquals(1L, player.ridingHorseId)
        val moved = HorseRules.dismountPoint(spawn.x, spawn.z, spawn.yaw)
        player.applyServerState(PlayerSnapshot(1L, moved.first, moved.second, moved.third, spawn.yaw))
        assertEquals(0L, player.ridingHorseId)
        assertEquals(moved.first, player.position.x, 0.001f)
        assertEquals(moved.third, player.position.z, 0.001f)
        assertFalse(WorldCollision.blocked(player.position.x, player.position.y, player.position.z))
    }
}
