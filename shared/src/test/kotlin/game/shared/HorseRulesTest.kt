package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HorseRulesTest {
    @Test
    fun `stable has two distinct mounts and open approach from the northern road`() {
        assertEquals(2, HorseRules.spawns.size)
        assertEquals(2, HorseRules.spawns.map { it.id }.toSet().size)
        assertEquals("Буран", HorseRules.spawn(1L)?.name)
        assertEquals("Вьюга", HorseRules.spawn(2L)?.name)
        for (spawn in HorseRules.spawns) {
            val y = Terrain.walkingHeight(spawn.x, spawn.z)
            assertFalse(WorldCollision.blocked(spawn.x, y, spawn.z), "${spawn.name} stuck at spawn")
            assertEquals(0f, y, 0.001f, "The stable pad must be level")
        }
        val approach = listOf(
            2.4f to 14.6f, 5.0f to 14.6f, 8.0f to 14.6f, 11.2f to 14.6f,
            13.2f to 14.8f, 13.0f to 16.6f, 14.4f to 15.6f,
        )
        for ((x, z) in approach) {
            val y = Terrain.walkingHeight(x, z)
            assertFalse(WorldCollision.blocked(x, y, z), "Approach blocked at $x,$z")
        }
        // Проходы в загоны не заставлены жердями: заезжать можно верхом.
        for ((x, z) in listOf(7.2f to 11.3f, 12.4f to 18.5f)) {
            val y = Terrain.walkingHeight(x, z)
            assertFalse(WorldCollision.blocked(x, y, z), "Paddock gate blocked at $x,$z")
        }
    }

    @Test
    fun `stable includes barn paddocks haystacks and tackle`() {
        val names = Stable.obstacles.map { it.name }.toSet()
        assertTrue("Стог" in names)
        assertTrue("Жерди загона" in names)
        assertTrue("Стена конюшни" in names)
        assertTrue("Кормушка" in names)
        assertTrue("Поилка" in names)
        assertTrue("Ясли" in names)
        assertTrue("Телега" in names)
        assertTrue("Коновязь" in names)
        assertTrue("Тюки сена" in names)
        assertTrue("Колода для посадки" in names)
        assertEquals(10, Stable.fences.size)
        // После поворота сарай стоит восточнее загонов, а его вход смотрит на запад.
        assertTrue(Stable.DOOR_X > Stable.CENTER_X)
        assertTrue(Stable.DOOR_X < Stable.BARN_X + 0.5f)
        assertTrue(Stable.obstacles.any { it.name == "Вывеска" && it.x < 5f })
        // Двор выходит к главной дороге и выровнен под постройки.
        assertTrue(Stable.yardMix(12.5f, 15.5f) > 0.99f)
        assertEquals(0f, Stable.flatFactor(12.5f, 15.5f))
        assertTrue(Stable.yardMix(40f, 40f) < 0.01f)
    }

    @Test
    fun `mounted speeds beat running and dismount point is free`() {
        assertTrue(HorseRules.TROT_SPEED > WorldCollision.WALK_SPEED)
        assertTrue(HorseRules.GALLOP_SPEED > WorldCollision.MAX_HORIZONTAL_SPEED)
        assertTrue(HorseRules.GALLOP_SPEED > HorseRules.TROT_SPEED)
        assertEquals(HorseRules.GALLOP_SPEED, HorseRules.maxHorizontalSpeed(true))
        assertTrue(HorseRules.JUMP_FORCE > 8f)
        for (spawn in HorseRules.spawns) {
            val (x, y, z) = HorseRules.dismountPoint(spawn.x + 1.4f, spawn.z + 0.4f, spawn.yaw)
            assertNotNull(Terrain.walkingHeight(x, z))
            assertFalse(WorldCollision.blocked(x, y, z), "Dismount point blocked for ${spawn.name}")
            assertTrue(y >= 0f)
        }
        assertTrue(HorseRules.inMountReach(1.2f, 0f, 1.1f))
        assertFalse(HorseRules.inMountReach(2.4f, 0f, 2.4f))
    }
}
