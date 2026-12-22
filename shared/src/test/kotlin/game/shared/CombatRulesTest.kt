package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CombatRulesTest {
    private fun sword(level: Int): CharacterProgress {
        var p = CharacterProgress.START
        for (strength in 2..9) p = p.raise(Attribute.STRENGTH, 10, strength)!!
        return p.practice(Skill.ONE_HANDED, level * 4)
    }

    @Test
    fun `sword abilities unlock exactly at each threshold`() {
        for (level in 0..100) {
            val p = sword(level)
            assertEquals(level >= 25, CombatRules.canBlock(p))
            assertEquals(level >= 50, CombatRules.canParry(p))
            assertEquals(level >= 75, CombatRules.canCounter(p))
            val guard = SwordGuard()
            guard.update(true, 10L)
            assertEquals(when {
                level < 25 -> 0
                level < 50 -> 7
                else -> 10
            }, guard.absorb(10, 0f, 0f, -1f, 100L, 0L, p))
            val hits = (0..3).map { roll -> CombatRules.swordHit(p, false) { roll } }
            assertEquals(if (level == 100) 1 else 0, hits.count { it == CombatKind.CRITICAL })
        }
        assertEquals(CombatKind.CRITICAL, CombatRules.swordHit(sword(100), true) { 0 })
        assertEquals(CombatKind.COUNTER, CombatRules.swordHit(sword(100), true) { 1 })
    }

    @Test
    fun `guard raised before windup only blocks`() {
        val guard = SwordGuard(CombatRules.NETWORK_ALLOWANCE)
        guard.update(true, 0L)
        assertEquals(7, guard.absorb(10, 0f, 0f, -1f, 600_000_001L, 1L, sword(50)))
    }

    @Test
    fun `parry consumes one press and expires even while poses arrive`() {
        val guard = SwordGuard(CombatRules.NETWORK_ALLOWANCE)
        guard.update(true, 0L)
        assertEquals(0, guard.absorb(10, 0f, 0f, 1f, 100_000_000L, 0L, sword(50)))
        assertEquals(1, guard.absorb(1, 0f, 0f, -1f, 350_000_000L, 0L, sword(50)))
        guard.update(true, 360_000_000L)
        assertEquals(7, guard.absorb(10, 0f, 0f, -1f, 360_000_000L, 0L, sword(50)))
        guard.update(false, 400_000_000L)
        guard.update(true, 500_000_000L)
        guard.update(true, 800_000_000L)
        assertEquals(7, guard.absorb(10, 0f, 0f, -1f, 1_200_000_001L, 500_000_000L, sword(50)))
        assertFalse(CombatRules.canCounter(CharacterProgress.START))
    }

    @Test
    fun `melee damage grows with level and counter adds a third`() {
        assertEquals(Leveling.attackDamage(1), CombatRules.meleeDamage(1, 0, 0, CombatKind.HIT))
        val base = CombatRules.meleeDamage(3, 4, 2, CombatKind.HIT)
        assertEquals(base + base / 2, CombatRules.meleeDamage(3, 4, 2, CombatKind.CRITICAL))
        assertEquals(base + base / 3, CombatRules.meleeDamage(3, 4, 2, CombatKind.COUNTER))
    }

    @Test
    fun `melee stamina cost drops linearly from twenty to ten with one handed skill`() {
        assertEquals(20f, CombatRules.meleeStaminaCost(0), 0.0001f)
        assertEquals(17.5f, CombatRules.meleeStaminaCost(25), 0.0001f)
        assertEquals(15f, CombatRules.meleeStaminaCost(50), 0.0001f)
        assertEquals(10.1f, CombatRules.meleeStaminaCost(99), 0.0001f)
        assertEquals(8f, CombatRules.meleeStaminaCost(100), 0.0001f)
        assertEquals(20f, CombatRules.meleeStaminaCost(-5), 0.0001f)
        assertEquals(8f, CombatRules.meleeStaminaCost(150), 0.0001f)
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
