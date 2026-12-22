package game.client

import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.StaminaRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StanceTest {
    @Test
    fun `local stance switch spends stamina and respects its cooldown`() {
        val player = Player()
        assertEquals(CombatStance.NEUTRAL, player.stance)

        assertTrue(player.switchStance(CombatStance.AGGRESSIVE))
        assertEquals(CombatStance.AGGRESSIVE, player.stance)
        assertEquals(StaminaRules.MAX - StanceRules.SWITCH_COST, player.stamina, 0.001f)
        // Повтор в окне отката отклоняется и не списывает силы дважды.
        assertFalse(player.switchStance(CombatStance.DEFENSIVE))
        assertEquals(CombatStance.AGGRESSIVE, player.stance)
        assertEquals(StaminaRules.MAX - StanceRules.SWITCH_COST, player.stamina, 0.001f)

        player.update(StanceRules.SWITCH_COOLDOWN_SECONDS + 0.05f, PlayerInput(), emptyList())
        assertTrue(player.switchStance(CombatStance.DEFENSIVE))
        assertEquals(StaminaRules.MAX - 2f * StanceRules.SWITCH_COST, player.stamina, 0.001f)
        assertFalse(player.switchStance(CombatStance.NEUTRAL))
        player.resetStance()
        assertEquals(CombatStance.NEUTRAL, player.stance)
    }

    @Test
    fun `exhausted hero cannot change stance for free`() {
        val player = Player()
        repeat(5) { assertTrue(player.spendAttackStamina(0)) }
        assertTrue(player.exhausted)
        assertFalse(player.switchStance(CombatStance.DEFENSIVE))
        assertEquals(CombatStance.NEUTRAL, player.stance)
        assertEquals(0f, player.stamina, 0.001f)
    }
}
