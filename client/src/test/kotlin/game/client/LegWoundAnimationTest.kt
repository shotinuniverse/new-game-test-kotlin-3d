package game.client

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import game.shared.PlayerSnapshot
import game.shared.Wounds

class LegWoundAnimationTest {
    @Test fun `wounded player walks and sprints with distinct animations and spends stamina`() {
        val player = Player()
        player.wounds = Wounds(legSeconds = 30f)
        repeat(30) { player.update(1f / 60f, PlayerInput(), emptyList()) }
        repeat(60) { player.update(1f / 60f, PlayerInput(forward = true), emptyList()) }
        assertEquals(SkeletalAnimator.State.WALK, player.locomotionState())
        val staminaBefore = player.stamina
        repeat(45) { player.update(1f / 60f, PlayerInput(forward = true, sprint = true), emptyList()) }
        assertEquals(SkeletalAnimator.State.SPRINT, player.locomotionState())
        assertTrue(player.sprintingNow)
        assertTrue(player.stamina < staminaBefore)
    }

    @Test fun `observer distinguishes wounded walk and sprint from snapshots`() {
        val player = Player()
        val first = PlayerSnapshot(1, 0f, 0f, 0f, 0f, legWound = 30f)
        player.adopt(first)
        player.updateAnimations(0.1f)
        player.adopt(first.copy(x = 0.15f))
        assertEquals(SkeletalAnimator.State.WALK, player.locomotionState())
        player.updateAnimations(0.1f)
        player.adopt(first.copy(x = 0.50f))
        assertEquals(SkeletalAnimator.State.SPRINT, player.locomotionState())
        player.adopt(first.copy(x = 0.50f, legWound = 0f))
        assertEquals(false, player.wounds.hasLeg)
    }

    @Test fun `wounded walk and sprint use the selected limp and loop cleanly`() {
        for (state in listOf(SkeletalAnimator.State.WALK, SkeletalAnimator.State.SPRINT)) {
            val model = SkeletalModel()
            SkeletalAnimator.animate(model, state, 0f, 0f)
            val healthyTilt = model.spine.animRot.z
            val healthyHeight = model.root.animPos.y
            SkeletalAnimator.animate(model, state, 0f, 0f, legWounded = true)
            assertNotEquals(healthyTilt, model.spine.animRot.z)
            assertNotEquals(healthyHeight, model.root.animPos.y)
            val tilt = model.spine.animRot.z
            val height = model.root.animPos.y
            val leg = model.leftLeg.animRot.x
            SkeletalAnimator.animate(model, state, (2 * PI).toFloat(), 0f, legWounded = true)
            assertEquals(tilt, model.spine.animRot.z, 0.0001f)
            assertEquals(height, model.root.animPos.y, 0.0001f)
            assertEquals(leg, model.leftLeg.animRot.x, 0.0001f)
            SkeletalAnimator.animate(model, state, 0f, 0f)
            assertEquals(healthyTilt, model.spine.animRot.z, 0.0001f)
        }
    }

    @Test fun `injury does not alter idle jump or crouch poses`() {
        for (state in listOf(SkeletalAnimator.State.IDLE, SkeletalAnimator.State.JUMP,
            SkeletalAnimator.State.FALL, SkeletalAnimator.State.CROUCH, SkeletalAnimator.State.CROUCH_WALK)) {
            val model = SkeletalModel()
            SkeletalAnimator.animate(model, state, 0.7f, 0.5f)
            val leg = model.leftLeg.animRot.x
            val tilt = model.spine.animRot.z
            SkeletalAnimator.animate(model, state, 0.7f, 0.5f, legWounded = true)
            assertEquals(leg, model.leftLeg.animRot.x, 0.0001f)
            assertEquals(tilt, model.spine.animRot.z, 0.0001f)
        }
    }
}
