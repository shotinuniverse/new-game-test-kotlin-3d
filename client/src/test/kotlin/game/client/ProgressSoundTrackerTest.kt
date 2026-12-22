package game.client

import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProgressSoundTrackerTest {
    @Test
    fun `first snapshot is silent and later attribute growth is reported`() {
        val tracker = ProgressSoundTracker()
        assertEquals(ProgressSoundCues(), tracker.advance(CharacterProgress.START))
        assertEquals(ProgressSoundCues(), tracker.advance(CharacterProgress.START))
        val raised = CharacterProgress.START.raise(Attribute.STRENGTH, 10, 2)!!
        val first = tracker.advance(raised)
        assertEquals(listOf(Attribute.STRENGTH), first.attributes)
        assertTrue(first.skills.isEmpty(), "a low attribute level does not yet lift a skill cap")

        val raisedAgain = raised.raise(Attribute.STRENGTH, 10, 3)!!
        val second = tracker.advance(raisedAgain)
        assertEquals(listOf(Attribute.STRENGTH), second.attributes)
        assertTrue(Skill.ONE_HANDED in second.skills, "raising the governing attribute lifts its cap")
        assertEquals(second.skills.distinct(), second.skills)
    }

    @Test
    fun `crossing a skill threshold is reported for that skill only`() {
        val tracker = ProgressSoundTracker()
        assertEquals(ProgressSoundCues(), tracker.advance(CharacterProgress.START))
        val trained = CharacterProgress.START.practice(Skill.ONE_HANDED, 100)
        assertEquals(25, trained.skillLevel(Skill.ONE_HANDED))
        val cues = tracker.advance(trained)
        assertTrue(cues.attributes.isEmpty())
        assertEquals(listOf(Skill.ONE_HANDED), cues.skills)
        assertEquals(ProgressSoundCues(), tracker.advance(trained))
    }

    @Test
    fun `a missing snapshot resets the silent baseline`() {
        val tracker = ProgressSoundTracker()
        val raised = CharacterProgress.START.raise(Attribute.CHARISMA, 10, 2)!!
        assertEquals(ProgressSoundCues(), tracker.advance(raised))
        assertEquals(ProgressSoundCues(), tracker.advance(null))
        assertEquals(ProgressSoundCues(), tracker.advance(CharacterProgress.START))
        assertEquals(listOf(Attribute.CHARISMA), tracker.advance(raised).attributes)
    }
}
