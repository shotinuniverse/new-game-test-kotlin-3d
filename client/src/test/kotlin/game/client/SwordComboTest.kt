package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SwordComboTest {
    @Test
    fun `buffer accepts one strike and each swing hits only once at contact`() {
        val combo = SwordCombo()
        combo.press()
        for (stage in 1..3) {
            assertEquals(stage, combo.stage)
            assertFalse(combo.advance(0.125f))
            if (stage < 3) repeat(5) { combo.press() }
            assertTrue(combo.advance(0.125f))
            assertFalse(combo.advance(0.125f))
            assertEquals(stage == 2, combo.linking)
            assertFalse(combo.advance(0.125f))
            assertEquals(stage == 2, combo.linkedFromPrevious)
        }
        assertEquals(0f, combo.progress)
        assertFalse(combo.advance(0.25f))
        combo.press()
        assertEquals(1, combo.stage)
    }

    @Test
    fun `long pause restarts overhead and cancel clears pending damage and queued strike`() {
        val combo = SwordCombo()
        combo.press()
        assertTrue(combo.advance(0.25f))
        combo.advance(0.75f)
        combo.press()
        assertEquals(1, combo.stage)
        combo.press()
        combo.cancel()
        assertFalse(combo.advance(0.25f))
        assertFalse(combo.advance(0.25f))
        assertEquals(0, combo.stage)
    }

    @Test
    fun `held second swing flows into rising cut without moving the grip at the seam`() {
        val combo = SwordCombo()
        combo.press()
        combo.press()
        combo.advance(0.5f)
        combo.advance(0.36f, held = true)
        assertTrue(combo.linking)
        val end = SkeletalModel()
        SkeletalAnimator.attack(end, 1f, 2, linking = true)
        combo.advance(0.15f)
        val start = SkeletalModel()
        SkeletalAnimator.attack(start, combo.progress, combo.stage, combo.linkedFromPrevious)
        assertEquals(end.rightArm.animRot, start.rightArm.animRot)
        assertEquals(end.elbow.animRot, start.elbow.animRot)
        assertEquals(end.wrist.animRot, start.wrist.animRot)
        assertEquals(end.blade.animRot, start.blade.animRot)
    }
}
