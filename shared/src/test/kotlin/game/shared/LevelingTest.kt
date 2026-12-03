package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class LevelingTest {
    @Test
    fun `each level needs 50 xp more than the previous`() {
        assertEquals(0, Leveling.xpForLevel(1))
        assertEquals(100, Leveling.xpForLevel(2))
        assertEquals(250, Leveling.xpForLevel(3))
        assertEquals(450, Leveling.xpForLevel(4))
    }

    @Test
    fun `level follows cumulative xp and stops at the cap`() {
        assertEquals(1, Leveling.levelForXp(0))
        assertEquals(1, Leveling.levelForXp(99))
        assertEquals(2, Leveling.levelForXp(100))
        assertEquals(2, Leveling.levelForXp(249))
        assertEquals(3, Leveling.levelForXp(250))
        assertEquals(Leveling.MAX_LEVEL, Leveling.levelForXp(Int.MAX_VALUE))
    }

    @Test
    fun `xp bar fills from the start of the level to the next one`() {
        assertEquals(0f, Leveling.progressToNext(0), 1e-6f)
        assertEquals(0.5f, Leveling.progressToNext(50), 1e-6f)
        assertEquals(0.5f, Leveling.progressToNext(175), 1e-6f)
        assertEquals(0f, Leveling.progressToNext(250), 1e-6f)
        assertEquals(1f, Leveling.progressToNext(Leveling.xpForLevel(Leveling.MAX_LEVEL)), 1e-6f)
    }

    @Test
    fun `level raises max hp and damage`() {
        assertEquals(100, Leveling.maxHp(1))
        assertEquals(120, Leveling.maxHp(2))
        assertEquals(25, Leveling.attackDamage(1))
        assertEquals(30, Leveling.attackDamage(2))
    }
}
