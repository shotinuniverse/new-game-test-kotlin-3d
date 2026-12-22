package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StanceRulesTest {
    private fun swordsman(level: Int): CharacterProgress {
        var progress = CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        return progress.practice(Skill.ONE_HANDED, level * 4)
    }

    @Test
    fun `stances trade outgoing damage for protection`() {
        assertEquals(100, StanceRules.outgoingDamage(100, CombatStance.NEUTRAL))
        assertEquals(125, StanceRules.outgoingDamage(100, CombatStance.AGGRESSIVE))
        assertEquals(85, StanceRules.outgoingDamage(100, CombatStance.DEFENSIVE))
        assertEquals(1, StanceRules.outgoingDamage(1, CombatStance.DEFENSIVE))

        assertEquals(100, StanceRules.incomingDamage(100, CombatStance.NEUTRAL))
        assertEquals(100, StanceRules.incomingDamage(100, CombatStance.AGGRESSIVE))
        assertEquals(85, StanceRules.incomingDamage(100, CombatStance.DEFENSIVE))
        assertEquals(1, StanceRules.incomingDamage(1, CombatStance.DEFENSIVE))
    }

    @Test
    fun `block absorb follows stance while parry still depends on skill`() {
        assertEquals(75, StanceRules.blockedDamage(100, CombatStance.NEUTRAL))
        assertEquals(50, StanceRules.blockedDamage(100, CombatStance.AGGRESSIVE))
        assertEquals(85, StanceRules.blockedDamage(100, CombatStance.DEFENSIVE))
        assertEquals(0, StanceRules.blockedDamage(0, CombatStance.DEFENSIVE))

        val guard = SwordGuard()
        guard.update(true, 1_000L)
        // Навык 25 даёт только обычный блок: стойка меняет долю поглощения.
        assertEquals(50, guard.absorb(100, 0f, 0f, -1f, 200L, 0L, swordsman(25), CombatStance.AGGRESSIVE))
        guard.update(false, 300L)
        guard.update(true, 400L)
        assertEquals(85, guard.absorb(100, 0f, 0f, -1f, 500L, 0L, swordsman(25), CombatStance.DEFENSIVE))
        // Навык ниже порога блока не открывает защиту даже в обороне.
        assertEquals(0, guard.absorb(100, 0f, 0f, -1f, 600L, 0L, swordsman(24), CombatStance.DEFENSIVE))

        val parry = SwordGuard(CombatRules.NETWORK_ALLOWANCE)
        parry.update(true, 0L)
        assertEquals(100, parry.absorb(100, 0f, 0f, -1f, 100_000_000L, 0L, swordsman(50), CombatStance.AGGRESSIVE))
    }

    @Test
    fun `stance switch needs stamina, is not allowed while exhausted and has a cooldown`() {
        assertTrue(StanceRules.canSwitch(StaminaRules.MAX, false, now = 5_000_000_000L, readyAt = 5_000_000_000L))
        assertFalse(StanceRules.canSwitch(StaminaRules.MAX, false, now = 5_000_000_000L, readyAt = 5_000_000_001L))
        assertFalse(StanceRules.canSwitch(StanceRules.SWITCH_COST - 1f, false, now = 0L, readyAt = Long.MIN_VALUE))
        assertFalse(StanceRules.canSwitch(StaminaRules.MAX, true, now = 0L, readyAt = Long.MIN_VALUE))
        assertEquals(350_000_000L, StanceRules.nanos(StanceRules.SWITCH_COOLDOWN_SECONDS))
        assertEquals(350_000_000L, StanceRules.readyAt(0L))
    }
}
