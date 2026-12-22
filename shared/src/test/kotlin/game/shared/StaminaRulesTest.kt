package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StaminaRulesTest {
    @Test
    fun `dodge is affordable only without exhaustion and with the full cost`() {
        assertTrue(StaminaRules.canDodge(25f, exhausted = false))
        assertFalse(StaminaRules.canDodge(24.99f, exhausted = false))
        assertFalse(StaminaRules.canDodge(100f, exhausted = true))
        assertTrue(StaminaRules.canPay(20f, exhausted = false, cost = 20f))
        assertFalse(StaminaRules.canPay(0f, exhausted = false, cost = 0.1f))
    }

    @Test
    fun `exhaustion starts at zero and clears at thirty`() {
        assertFalse(StaminaRules.exhaustionState(stamina = 25f, wasExhausted = false))
        assertFalse(StaminaRules.exhaustionState(stamina = 1f, wasExhausted = false))
        assertTrue(StaminaRules.exhaustionState(stamina = 0f, wasExhausted = false))
        assertTrue(StaminaRules.exhaustionState(stamina = 29.99f, wasExhausted = true))
        assertFalse(StaminaRules.exhaustionState(stamina = 30f, wasExhausted = true))
    }

    @Test
    fun `movement and recovery rates match the character sheet`() {
        assertEquals(0.28f, StaminaRules.DODGE_SECONDS)
        assertEquals(0.85f, StaminaRules.DODGE_COOLDOWN_SECONDS)
        assertEquals(1.25f, StaminaRules.RECOVERY_DELAY_SECONDS)
        assertEquals(25f, StaminaRules.DODGE_COST)
        assertEquals(12.5f, StaminaRules.SPRINT_DRAIN_PER_SECOND)
        assertEquals(20f, StaminaRules.recoveryPerSecond(idle = true))
        assertEquals(12f, StaminaRules.recoveryPerSecond(idle = false))
        assertEquals(30f, StaminaRules.EXHAUSTION_CLEAR)
        assertEquals(1_250_000_000L, StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS))
    }
}
