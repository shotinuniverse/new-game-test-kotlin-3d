package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttackStaminaTest {
    @Test
    fun `attack stamina cost is progressive with one handed skill`() {
        val novice = Player()
        assertTrue(novice.spendAttackStamina(0))
        assertEquals(80f, novice.stamina, 0.001f)

        val trained = Player()
        assertTrue(trained.spendAttackStamina(50))
        assertEquals(85f, trained.stamina, 0.001f)

        val master = Player()
        assertTrue(master.spendAttackStamina(100))
        assertEquals(92f, master.stamina, 0.001f)
    }

    @Test
    fun `attack is blocked without enough stamina and when exhausted`() {
        val player = Player()
        repeat(4) { assertTrue(player.spendAttackStamina(0)) }
        assertEquals(20f, player.stamina, 0.001f)
        assertFalse(player.exhausted)
        assertTrue(player.spendAttackStamina(0))
        assertEquals(0f, player.stamina, 0.001f)
        assertTrue(player.exhausted)

        assertFalse(player.spendAttackStamina(0))
        assertEquals(0f, player.stamina, 0.001f)

        // Даже если запас чуть выше стоимости, одышка не даёт начать новый удар.
        val tired = Player()
        repeat(10) { assertTrue(tired.spendAttackStamina(100)) }
        assertTrue(tired.spendAttackStamina(0))
        assertTrue(tired.exhausted)
        repeat(25) { tired.update(0.1f, PlayerInput(), emptyList()) }
        assertTrue(tired.stamina in 20f..29.99f, "stamina=${tired.stamina}")
        assertTrue(tired.exhausted)
        val before = tired.stamina
        assertFalse(tired.spendAttackStamina(100))
        assertEquals(before, tired.stamina, 0.001f)
    }
}
