package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WoundRulesTest {
    @Test
    fun `a heavy hit can wound a limb and hardiness lowers the chance`() {
        val trial = CharacterProgress.START
        var trained = trial
        for (strength in 2..3) trained = trained.raise(Attribute.STRENGTH, 4, strength)!!
        trained = trained.practice(Skill.HARDINESS, 26 * 4)
        assertTrue(WoundRules.chance(12, trained) < WoundRules.chance(12, trial))
        assertTrue(WoundRules.duration(trained) < WoundRules.duration(trial))
        val wounded = WoundRules.consider(12, Wounds.NONE, trial, 0f, 0.1f)
        assertTrue(wounded.hasLeg)
        assertFalse(wounded.hasArm)
        val arm = WoundRules.consider(12, Wounds.NONE, trial, 0f, 0.9f)
        assertTrue(arm.hasArm)
    }

    @Test
    fun `repeated leg wounds refresh the timer and never drop speed below the floor`() {
        var wounds = Wounds.NONE
        repeat(8) { wounds = WoundRules.apply(wounds, WoundKind.LEG, CharacterProgress.START) }
        assertEquals(WoundRules.BASE_DURATION_SECONDS, wounds.legSeconds, 0.001f)
        assertTrue(WoundRules.speedFactor(wounds) >= WoundRules.MIN_SPEED)
        assertEquals(WoundRules.LEG_SPEED, WoundRules.speedFactor(wounds), 0.0001f)
        val both = WoundRules.apply(wounds, WoundKind.ARM, CharacterProgress.START)
        assertTrue(both.hasLeg && both.hasArm)
        assertTrue(WoundRules.speedFactor(both) >= WoundRules.MIN_SPEED)
    }

    @Test
    fun `bandage clears both wounds and time also ends them`() {
        val wounded = Wounds(20f, 12f)
        assertEquals(Wounds.NONE, WoundRules.treat(wounded))
        val later = WoundRules.tick(wounded, 20f, CharacterProgress.START)
        assertFalse(later.hasLeg)
        assertFalse(later.hasArm)
        assertTrue(WoundRules.pistolSpread(0.1f, Wounds(armSeconds = 5f)) > 0.1f)
        assertFalse(WoundRules.swordHits(Wounds(armSeconds = 5f), 0.1f))
        assertTrue(WoundRules.swordHits(Wounds.NONE, 0.1f))
        assertEquals(listOf("Тело цело: ранений нет"), WoundRules.notebookLines(Wounds.NONE))
        assertTrue(WoundRules.notebookLines(Wounds(legSeconds = 9f)).single().contains("Нога ранена"))
    }
}
