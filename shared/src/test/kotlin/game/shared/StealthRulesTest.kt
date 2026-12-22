package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StealthRulesTest {
    // Наблюдатель смотрит в +Z: вектор взгляда (0, 1).
    private val lookX = 0f
    private val lookZ = 1f

    @Test
    fun `standing hero is noticed from any side within detection range`() {
        assertTrue(StealthRules.notices(lookX, lookZ, 0f, 1f, 7.9f, 8f, crouching = false))
        assertTrue(StealthRules.notices(lookX, lookZ, 0f, -1f, 7.9f, 8f, crouching = false))
        assertFalse(StealthRules.notices(lookX, lookZ, 0f, -1f, 8.1f, 8f, crouching = false))
    }

    @Test
    fun `crouching behind hides until close enough to hear`() {
        assertFalse(StealthRules.notices(lookX, lookZ, 0f, -1f, 5f, 8f, crouching = true))
        assertTrue(StealthRules.notices(lookX, lookZ, 0f, -1f, 0.7f, 8f, crouching = true))
        // Сбоку от присевшего враг тоже полагается только на шаги вплотную.
        assertFalse(StealthRules.notices(lookX, lookZ, 0.8f, -0.2f, 0.9f, 8f, crouching = true))
        assertTrue(StealthRules.notices(lookX, lookZ, 0.8f, -0.2f, 0.7f, 8f, crouching = true))
    }

    @Test
    fun `crouching is seen in front only at half range`() {
        assertTrue(StealthRules.notices(lookX, lookZ, 0f, 1f, 3.9f, 8f, crouching = true))
        assertFalse(StealthRules.notices(lookX, lookZ, 0f, 1f, 4.1f, 8f, crouching = true))
        // 120-градусный сектор: направление ровно вбок уже не перед.
        assertFalse(StealthRules.notices(lookX, lookZ, 1f, 0f, 3f, 8f, crouching = true))
    }

    @Test
    fun `back arc covers sixty degrees behind the observer`() {
        assertTrue(StealthRules.inBackArc(lookX, lookZ, 0f, -1f))
        assertTrue(StealthRules.inBackArc(lookX, lookZ, 0.866f, -0.5f))
        assertFalse(StealthRules.inBackArc(lookX, lookZ, 0.866f, 0.5f))
        assertFalse(StealthRules.inBackArc(lookX, lookZ, 0f, 1f))
        assertFalse(StealthRules.inBackArc(0f, 0f, 0f, -1f))
    }

    @Test
    fun `front cone is the forward sixty degree half of the view`() {
        assertTrue(StealthRules.inFrontCone(lookX, lookZ, 0f, 1f))
        assertTrue(StealthRules.inFrontCone(lookX, lookZ, 0.866f, 0.5f))
        assertFalse(StealthRules.inFrontCone(lookX, lookZ, 0.866f, -0.5f))
        assertFalse(StealthRules.inFrontCone(0f, 0f, 0f, 1f))
    }

    @Test
    fun `backstab grows with dexterity and stealth but stays capped`() {
        assertEquals(1.5f, StealthRules.backstabMultiplier(1, 0), 0.0001f)
        assertEquals(1.5f, StealthRules.backstabMultiplier(0, 0), 0.0001f)
        assertEquals(2.05f, StealthRules.backstabMultiplier(12, 0), 0.0001f)
        assertEquals(2f, StealthRules.backstabMultiplier(1, 100), 0.0001f)
        assertEquals(StealthRules.BACKSTAB_MAX, StealthRules.backstabMultiplier(12, 100), 0.0001f)
        assertEquals(60, StealthRules.backstabDamage(40, 1, 0))
        assertEquals(82, StealthRules.backstabDamage(40, 12, 0))
        assertEquals(80, StealthRules.backstabDamage(40, 1, 100))
        assertEquals(100, StealthRules.backstabDamage(40, 12, 100))
    }
}
