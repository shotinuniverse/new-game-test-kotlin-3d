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
}
