package game.shared

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlintlockTest {
    @Test
    fun `projectiles take time curve down and stop at a wall`() {
        val origin = ShotPoint(3f, 1.1f, -1f)
        val protected = ShotTarget(1, ShotPoint(3f, 0f, -4.25f), 0.4f, 1.5f)
        val shot = Flintlock.fire(origin, 0f, 0f, 0f, Random(0))
        assertNull(shot.advance(0.025f, listOf(protected)))
        assertTrue(shot.view().point.y < origin.y)
        val impact = shot.advance(0.2f, listOf(protected))!!
        assertNull(impact.targetId)
        assertTrue(impact.point.z in -2.34f..-2.25f)
        assertTrue(shot.finished)
        assertFalse(Flintlock.clearLine(origin, ShotPoint(3f, 1.1f, -4.25f)))
    }

    @Test
    fun `open targets get hit nearby but projectiles expire before distant targets`() {
        val origin = ShotPoint(0f, 1.2f, 0f)
        val near = ShotTarget(2, ShotPoint(0f, 0f, -4f), 0.32f, 1.5f)
        val far = ShotTarget(3, ShotPoint(0f, 0f, -22f), 0.32f, 1.5f)
        val nearby = Flintlock.fire(origin, 0f, 0f, 0f).advance(0.3f, listOf(near, far))!!
        val distant = Flintlock.fire(origin, 0f, 0f, 0f).advance(1f, listOf(far))!!
        assertEquals(2L, nearby.targetId)
        assertNull(distant.targetId)
        assertTrue(distant.point.z > -17f)
        assertTrue(Flintlock.damage(nearby.elapsed, false) > Flintlock.damage(distant.elapsed, false))
    }

    @Test
    fun `untrained shots spread and the bandit draws before firing or swinging`() {
        val origin = ShotPoint(0f, 1.2f, 0f)
        val span = Flintlock.spread(1, 0)
        val first = Flintlock.fire(origin, 0f, 0f, span, Random(1))
        val second = Flintlock.fire(origin, 0f, 0f, span, Random(2))
        first.advance(0.22f, emptyList())
        second.advance(0.22f, emptyList())
        assertNotEquals(first.view().point, second.view().point)
        assertTrue(Flintlock.spread(9, 50) < span)
        val arms = BanditArms()
        assertEquals(BanditArms.Action.WAIT, arms.update(0.1f, 6f, true))
        assertEquals(Weapon.PISTOL, arms.weapon)
        assertEquals(BanditArms.Action.FIRE, arms.update(0.5f, 6f, true))
        assertEquals(BanditArms.Action.WAIT, arms.update(0.5f, 6f, true))
        assertEquals(BanditArms.Action.WAIT, arms.update(0.1f, 1f, true))
        assertEquals(Weapon.SWORD, arms.weapon)
        assertEquals(BanditArms.Action.SWING, arms.update(0.5f, 1f, true))
        assertTrue(Terrain.height(Flintlock.bandit.x, Flintlock.bandit.z) > Terrain.WATER_LEVEL)
    }

    @Test
    fun `weapon state and projectile views round trip`() {
        val from = ShotPoint(0f, 1f, 0f)
        val to = ShotPoint(0f, 0.9f, -1f)
        val snapshot = WorldSnapshot(1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f, weapon = Weapon.PISTOL,
            pistolLoaded = false, reloadSeconds = 2f)), projectiles = listOf(ProjectileView(from, to)),
            entities = listOf(EntitySnapshot(1005, 0f, 0f, 0f, 0f, Flintlock.BANDIT_TYPE, 90, 90, weapon = Weapon.PISTOL)))
        assertEquals(snapshot, GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(snapshot)))
        assertEquals(ClientCommand.Fire(1, 0.45f), GameProtocol.parseRequest(GameProtocol.fireRequest(1, 0.45f)))
        assertNull(GameProtocol.parseRequest("FIRE 1 NaN"))
        assertNull(GameProtocol.parseRequest("FIRE 1 1.6"))
    }

    @Test
    fun `misfire chance depends on skill, wear and damp powder`() {
        assertEquals(0.10f, Flintlock.misfireChance(0), 0.0001f)
        assertEquals(0.055f, Flintlock.misfireChance(50), 0.0001f)
        assertEquals(0.01f, Flintlock.misfireChance(100), 0.0001f)
        assertEquals(0.16f, Flintlock.misfireChance(0, condition = 0), 0.0001f)
        assertEquals(0.25f, Flintlock.misfireChance(0, wet = true), 0.0001f)
        assertEquals(0.085f, Flintlock.misfireChance(50, condition = 50), 0.0001f)
        assertTrue(Flintlock.misfireChance(0, condition = -20) <= Flintlock.MAX_MISFIRE_CHANCE)
        assertTrue(Flintlock.misfires(0, 0.0999f))
        assertFalse(Flintlock.misfires(0, 0.10f))
        assertTrue(Flintlock.misfires(100, 0.009f))
        assertFalse(Flintlock.misfires(100, 0.01f))
    }

    @Test
    fun `misfire combat event keeps its shooter through the protocol`() {
        val event = CombatEvent(7, CombatKind.MISFIRE, 0, 1f, 1.13f, -2f,
            fromX = 1f, fromY = 1.95f, fromZ = -2f, attackerId = 42)
        val snapshot = WorldSnapshot(42, listOf(PlayerSnapshot(42, 1f, 0f, -2f, 0f)), combat = listOf(event))
        val encoded = GameProtocol.encodeSnapshot(snapshot).also {
            assertTrue(it.contains("\nB 7 MISFIRE::42 0 "))
        }
        assertEquals(snapshot, GameProtocol.parseSnapshot(encoded))
    }
}
