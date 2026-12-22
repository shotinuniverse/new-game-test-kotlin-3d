package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SwordComboTest {
    @Test
    fun `every skill level has different second and third cuts with a continuous linked grip`() {
        fun pose(skill: Int, stage: Int, progress: Float, linked: Boolean = false, linking: Boolean = false): SkeletalModel {
            val model = SkeletalModel()
            SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, 0f, 0f)
            SkeletalAnimator.swordAttack(model, progress, skill, stage, linked, linking)
            return model
        }
        for (skill in listOf(0, 25, 50, 75, 100)) {
            val second = pose(skill, 2, 0.5f)
            val third = pose(skill, 3, 0.5f, linked = true)
            assertTrue(second.blade.animRot.z > 0f)
            assertTrue(third.blade.animRot.z < 0f)
            assertTrue(second.root.animRot.y > third.root.animRot.y)
            val firstEnd = pose(skill, 1, 1f)
            val secondStart = pose(skill, 2, 0f)
            assertEquals(firstEnd.rightArm.animRot, secondStart.rightArm.animRot)
            assertEquals(firstEnd.wrist.animRot, secondStart.wrist.animRot)
            assertEquals(firstEnd.blade.animRot, secondStart.blade.animRot)
            val end = pose(skill, 2, 1f, linking = true)
            val start = pose(skill, 3, 0f, linked = true)
            assertEquals(end.rightArm.animRot, start.rightArm.animRot)
            assertEquals(end.elbow.animRot, start.elbow.animRot)
            assertEquals(end.wrist.animRot, start.wrist.animRot)
            assertEquals(end.blade.animRot, start.blade.animRot)
        }
        for (stage in 2..3) {
            val poses = listOf(0, 25, 50, 75, 100).map { pose(it, stage, 0.5f).root.animRot.y }
            assertEquals(5, poses.toSet().size)
        }
    }

    @Test
    fun `sword skill changes body motion while preserving attack timing and weapon pose`() {
        fun pose(level: Int, progress: Float): SkeletalModel {
            val model = SkeletalModel()
            SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, 0f, 0f)
            SkeletalAnimator.swordAttack(model, progress, level, 1)
            return model
        }
        val beginner = pose(0, 0.44f)
        val expert = pose(75, 0.44f)
        val master = pose(100, 0.44f)
        assertTrue(expert.root.animRot.y > beginner.root.animRot.y)
        assertTrue(master.root.animPos.y < expert.root.animPos.y)
        assertTrue(master.leftLeg.animRot.z < expert.leftLeg.animRot.z)
        assertEquals(expert.blade.animRot, master.blade.animRot)
        assertEquals(pose(24, 0.44f).root.animRot.y, beginner.root.animRot.y)
        assertEquals(pose(49, 0.44f).root.animRot.y, pose(25, 0.44f).root.animRot.y)
        assertEquals(0f, pose(100, 0f).root.animRot.y)
        assertEquals(0f, pose(100, 1f).root.animRot.y)
    }

    @Test
    fun `remote swing advances once and a respawn cancels it`() {
        val remote = Player()
        val initial = game.shared.PlayerSnapshot(2, 0f, 0f, 0f, 0f, swordSkill = 75)
        remote.adopt(initial)
        val swing = initial.copy(swordSwing = 1, swordSwingAge = 0.05f)
        remote.adopt(swing)
        assertEquals(75, remote.swordSkill)
        assertEquals(0.6f, remote.getAttackAnimProgress(), 0.001f)
        remote.updateAnimations(0.05f)
        val advanced = remote.getAttackAnimProgress()
        remote.adopt(swing)
        assertEquals(advanced, remote.getAttackAnimProgress())
        remote.adopt(swing.copy(respawnCount = 1))
        assertEquals(0f, remote.getAttackAnimProgress())
        remote.adopt(swing.copy(swordSwing = 2, respawnCount = 1, swordSwingAge = 0.05f,
            swordSwingStartsAtWindup = true, swordSwingStage = 3, swordSwingLinked = true))
        assertEquals(0.1f, remote.getAttackAnimProgress(), 0.001f)
        assertEquals(3, remote.remoteSwingStage)
    }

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
    fun `swing does not start when its stamina cost cannot be paid`() {
        val combo = SwordCombo()
        combo.press { false }
        assertEquals(0, combo.stage)
        assertEquals(0L, combo.swingSerial)
        assertFalse(combo.advance(0.25f))

        var paid = 0
        combo.press { paid++; true }
        assertEquals(1, combo.stage)
        assertEquals(1L, combo.swingSerial)
        assertEquals(1, paid)
        combo.press()
        assertTrue(combo.advance(0.5f) { paid++; false })
        assertEquals(1L, combo.swingSerial)
        assertEquals(2, paid)
        assertFalse(combo.advance(0.25f, held = true) { paid++; false })
        assertEquals(1L, combo.swingSerial)
        assertEquals(2, paid)
        combo.press { paid++; true }
        assertEquals(2, combo.swingSerial)
        assertEquals(2, combo.stage)
        assertEquals(3, paid)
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
    fun `swing sound fires once at windup end and cancel suppresses it`() {
        val combo = SwordCombo()
        combo.press()
        assertFalse(combo.consumeSwingSound())
        combo.advance(0.1f)
        assertFalse(combo.consumeSwingSound())
        combo.advance(0.05f)
        assertTrue(combo.consumeSwingSound())
        assertFalse(combo.consumeSwingSound())
        assertFalse(combo.advance(0.05f))
        assertFalse(combo.consumeSwingSound())

        combo.cancel()
        assertFalse(combo.consumeSwingSound())
        combo.press()
        combo.advance(0.1f)
        combo.cancel()
        assertFalse(combo.consumeSwingSound())
        assertFalse(combo.advance(0.2f))
        assertFalse(combo.consumeSwingSound())
    }

    @Test
    fun `cancel resets recovery and lets the next overhead start without a stale impact`() {
        val combo = SwordCombo()
        combo.press()
        combo.advance(0.15f)
        combo.cancel()
        assertEquals(0f, combo.cooldown)
        assertEquals(0f, combo.progress)
        combo.press()
        assertEquals(1, combo.stage)
        assertEquals(2L, combo.swingSerial)
        assertFalse(combo.advance(0.1f))
        assertTrue(combo.advance(0.15f))
        assertFalse(combo.advance(0.25f))
    }

    @Test
    fun `remote swing sound fires once when the visible blade passes windup`() {
        val remote = Player()
        val initial = game.shared.PlayerSnapshot(2, 0f, 0f, 0f, 0f, swordSkill = 75)
        remote.adopt(initial)
        val swing = initial.copy(swordSwing = 1, swordSwingAge = 0.05f, swordSwingStartsAtWindup = true)
        remote.adopt(swing)
        assertFalse(remote.consumeSwingSound())
        remote.updateAnimations(0.08f)
        assertFalse(remote.consumeSwingSound())
        remote.updateAnimations(0.05f)
        assertTrue(remote.consumeSwingSound())
        assertFalse(remote.consumeSwingSound())
        remote.updateAnimations(0.05f)
        assertFalse(remote.consumeSwingSound())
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
