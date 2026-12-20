package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdventureTest {
    @Test
    fun `long guns require both attributes and gathering has its own limit`() {
        var progress = CharacterProgress.START
        for (value in 2..9) progress = progress.raise(Attribute.DEXTERITY, 30, value)!!
        for (value in 2..3) progress = progress.raise(Attribute.STRENGTH, 30, value)!!
        assertEquals(75, progress.skillCap(Skill.LONG_GUNS))
        assertEquals(100, progress.skillCap(Skill.PISTOLS))
        progress = progress.raise(Attribute.STRENGTH, 30, 4)!!
        assertEquals(100, progress.skillCap(Skill.LONG_GUNS))

        for (value in 2..9) progress = progress.raise(Attribute.INTELLECT, 30, value)!!
        assertEquals(100, progress.skillCap(Skill.GATHERING))
        assertEquals(1, progress.attribute(Attribute.ARCANE_KNOWLEDGE))
    }

    @Test
    fun `practice preserves a bounded reserve until practice after raising the limit`() {
        val skill = Skill.ONE_HANDED
        val atCap = CharacterProgress.START.practice(skill, 10_000)
        assertEquals(25, atCap.skillLevel(skill))
        val raised = atCap.raise(Attribute.STRENGTH, 1, 2)!!.raise(Attribute.STRENGTH, 2, 3)!!
        assertEquals(0, raised.attributePoints(2))
        assertEquals(null, raised.raise(Attribute.DEXTERITY, 2, 2))
        assertEquals(25, raised.skillLevel(skill))
        assertEquals(50, raised.skillCap(skill))
        val resumed = CharacterProgress.decode(raised.encode()).practice(skill, 4)
        assertEquals(30, resumed.skillLevel(skill))
    }

    @Test
    fun `a book teaches once even after restoring progress`() {
        val book = SkillBook.HORSES
        val studied = CharacterProgress.START.read(book)!!
        assertEquals(10, studied.skillLevel(book.skill))
        assertEquals(null, CharacterProgress.decode(studied.encode()).read(book))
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
        val event = CombatEvent(12, CombatKind.HIT, 24, 5f, 0.85f, 1f, 2f, 1f, 1f)
        val snapshot = WorldSnapshot(1, listOf(PlayerSnapshot(1, 2f, 0f, 1f, 0f)),
            adventure = state.snapshot(), combat = listOf(event))
        val progress = CharacterProgress.START.practice(Skill.ONE_HANDED, CharacterProgress.COMBAT_XP)
        val restored = GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(snapshot.copy(progress = progress)))
        assertEquals(snapshot, restored.copy(progress = null))
        assertEquals(progress.encode(), restored.progress!!.encode())
        assertEquals(ClientCommand.RaiseAttribute(1, Attribute.STRENGTH, 2),
            GameProtocol.parseRequest(GameProtocol.raiseAttributeRequest(1, Attribute.STRENGTH, 2)))
        assertEquals(null, GameProtocol.parseRequest("ATTRIBUTE 1 STRENGTH 13"))
        assertEquals(null, GameProtocol.parseRequest("CAST 1 0 0"))
        assertEquals(null, GameProtocol.parseRequest("LEARN 1 0"))
    }
}
