package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdventureTest {
    @Test
    fun `mana cooldown and shield expire independently`() {
        val adventure = AdventureState()
        assertFalse(adventure.learn(Skill.METEOR, 1))
        assertTrue(adventure.learn(Skill.SHIELD, 1))
        assertFalse(adventure.learn(Skill.SHIELD, 1))
        adventure.cast(Skill.SHIELD)
        assertEquals(80f, adventure.snapshot(1).mana)
        assertEquals(12, adventure.absorb(12))
        assertEquals(18, adventure.snapshot(1).shield)
        adventure.tick(7f)
        assertEquals(0, adventure.absorb(9))
        assertFalse(adventure.canCast(Skill.SHIELD))
        adventure.tick(2f)
        assertTrue(adventure.canCast(Skill.SHIELD))
    }

    @Test
    fun `quest counts only matching objectives and completes once`() {
        val adventure = AdventureState()
        adventure.progress(QuestType.KILL, QuestTarget.CREEP)
        assertEquals(0, adventure.questCount)
        assertFalse(adventure.progress(QuestType.TALK, QuestTarget.MERCHANT))
        repeat(3) { assertFalse(adventure.progress(QuestType.KILL, QuestTarget.CREEP)) }
        assertEquals(2, adventure.questStep)
        assertTrue(adventure.progress(QuestType.TALK, QuestTarget.MERCHANT))
        assertFalse(adventure.progress(QuestType.TALK, QuestTarget.MERCHANT))
    }

    @Test
    fun `snapshots round trip progression and combat with old player rows`() {
        val state = AdventureState(questStep = 1, questCount = 2)
        state.learn(Skill.FIREBALL, 1)
        state.cast(Skill.FIREBALL)
        val event = CombatEvent(12, CombatKind.FIRE, 24, 5f, 0.85f, 1f, 2f, 1f, 1f)
        val snapshot = WorldSnapshot(1, listOf(PlayerSnapshot(1, 2f, 0f, 1f, 0f)),
            adventure = state.snapshot(1), combat = listOf(event))
        assertEquals(snapshot, GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(snapshot)))
        assertEquals(ClientCommand.Cast(1, Skill.FIREBALL, 0), GameProtocol.parseRequest("CAST 1 0 0"))
        assertEquals(null, GameProtocol.parseRequest("CAST 1 8 0"))
    }
}
