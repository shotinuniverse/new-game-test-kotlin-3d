package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CombatRulesTest {
    @Test
    fun `melee damage grows with level and counter adds a third`() {
        assertEquals(Leveling.attackDamage(1), CombatRules.meleeDamage(1, 0, 0, false))
        val base = CombatRules.meleeDamage(3, 4, 2, false)
        assertEquals(base + base / 3, CombatRules.meleeDamage(3, 4, 2, true))
    }

    @Test
    fun `armor never reduces a landed hit below one`() {
        assertEquals(1, CombatRules.mitigatedDamage(10, 8, 5))
        assertEquals(7, CombatRules.mitigatedDamage(10, 2, 1))
        assertEquals(CombatRules.GUARDIAN_DAMAGE, CombatRules.creepHitDamage(true))
        assertEquals(CombatRules.CREEP_ATTACK_DAMAGE, CombatRules.creepHitDamage(false))
    }

    @Test
    fun `merchant talk and creep kill share the same rewards`() {
        val adventure = AdventureState()
        val start = CharacterProgress.START
        val accepted = AdventureRules.talkToMerchant(adventure, start)
        assertTrue(accepted.accepted)
        assertEquals(0, accepted.gold)

        adventure.progress(QuestType.KILL, QuestTarget.CREEP)
        adventure.progress(QuestType.KILL, QuestTarget.CREEP)
        adventure.progress(QuestType.KILL, QuestTarget.CREEP)
        val paid = AdventureRules.talkToMerchant(adventure, start)
        assertTrue(paid.completed)
        assertEquals(FirstQuest.GOLD, paid.gold)
        assertEquals(FirstQuest.XP, paid.xp)

        val kill = AdventureRules.afterCreepKill(
            AdventureState(questStep = 1), start, Laboratory.BRIEFED,
            bandit = false, guardian = true, skill = Skill.ONE_HANDED,
        )
        assertEquals(CombatRules.CREEP_GOLD_REWARD, kill.gold)
        assertEquals(CombatRules.CREEP_XP_REWARD, kill.xp)
        assertEquals(Laboratory.CABINET_UNLOCKED, kill.laboratory)
        assertTrue(kill.unlockedCabinet)
        assertFalse(
            AdventureRules.afterCreepKill(
                AdventureState(), start, 0, bandit = true, guardian = false, skill = Skill.PISTOLS,
            ).unlockedCabinet,
        )
    }
}
