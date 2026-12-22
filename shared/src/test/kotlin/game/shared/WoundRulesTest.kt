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

    @Test
    fun `hardiness steps lower bleed chance and each level shortens the bleed`() {
        val trial = CharacterProgress.START
        assertEquals(0.18f, WoundRules.bleedChance(trial), 0.0001f)
        assertEquals(48f, WoundRules.bleedDuration(trial), 0.001f)
        assertEquals(0.16f, WoundRules.bleedChance(hardy(25)), 0.0001f)
        assertEquals(0.14f, WoundRules.bleedChance(hardy(50)), 0.0001f)
        assertEquals(0.12f, WoundRules.bleedChance(hardy(75)), 0.0001f)
        assertEquals(0.10f, WoundRules.bleedChance(hardy(100)), 0.0001f)
        assertEquals(43.2f, WoundRules.bleedDuration(hardy(25)), 0.001f)
        assertEquals(38.4f, WoundRules.bleedDuration(hardy(50)), 0.001f)
        assertEquals(33.6f, WoundRules.bleedDuration(hardy(75)), 0.001f)
        assertEquals(28.8f, WoundRules.bleedDuration(hardy(100)), 0.001f)
        assertTrue(WoundRules.bleedDuration(hardy(1)) < WoundRules.bleedDuration(trial))
    }

    @Test
    fun `a failed wound check can open a bleed and a wound blocks that bleed`() {
        val trial = CharacterProgress.START
        val missedWound = WoundRules.consider(12, Wounds.NONE, trial, 1f, 0.1f, 0f, 0.1f)
        assertFalse(missedWound.active)
        assertTrue(missedWound.hasLegBleed)
        assertEquals(WoundRules.HEAVY_BLEED, missedWound.legBleedRate, 0.0001f)
        val light = WoundRules.consider(4, Wounds.NONE, trial, 1f, 0.9f, 0f, 0.9f)
        assertTrue(light.hasArmBleed)
        assertEquals(WoundRules.LIGHT_BLEED, light.armBleedRate, 0.0001f)
        val wounded = WoundRules.consider(12, Wounds.NONE, trial, 0f, 0.1f, 0f, 0.1f)
        assertTrue(wounded.hasLeg)
        assertFalse(wounded.bleeding)
        val blocked = WoundRules.consider(12, wounded, trial, 1f, 0.1f, 0f, 0.1f)
        assertTrue(blocked.hasLeg)
        assertFalse(blocked.hasLegBleed)
        assertTrue(blocked.hasArmBleed)
        val bothWounded = WoundRules.apply(wounded, WoundKind.ARM, trial)
        val neither = WoundRules.consider(12, bothWounded, trial, 1f, 0.1f, 0f, 0.1f)
        assertFalse(neither.bleeding)
        val replaced = WoundRules.apply(missedWound, WoundKind.LEG, trial)
        assertTrue(replaced.hasLeg)
        assertFalse(replaced.hasLegBleed)
    }

    @Test
    fun `bleed drains health over time and a bandage stops it`() {
        val bleeding = WoundRules.applyBleed(Wounds.NONE, WoundKind.LEG, 12, CharacterProgress.START)
        val (lost, carry) = WoundRules.drain(bleeding, 2f, 0f)
        assertEquals(1, lost)
        assertEquals(0.2f, carry, 0.0001f)
        val later = WoundRules.tick(bleeding, 48f, CharacterProgress.START)
        assertFalse(later.bleeding)
        assertEquals(0f, later.legBleedRate)
        assertEquals(Wounds.NONE, WoundRules.treat(bleeding))
        assertTrue(WoundRules.notebookLines(bleeding).single().contains("Нога кровоточит"))
        assertEquals("Кровь идёт из ноги", WoundRules.notice(Wounds.NONE, bleeding))
    }

    private fun hardy(level: Int): CharacterProgress {
        var progress = CharacterProgress.START
        val strength = when {
            level >= 100 -> 9
            level >= 75 -> 6
            level >= 50 -> 3
            else -> 1
        }
        for (value in 2..strength) progress = progress.raise(Attribute.STRENGTH, 12, value)!!
        return progress.practice(Skill.HARDINESS, level * 4)
    }
}
