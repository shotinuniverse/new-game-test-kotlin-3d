package game.client

import kotlin.math.sin

object SkeletalAnimator {

    sealed class State {
        data object IDLE : State()
        data object WALK : State()
        data object SPRINT : State()
        data object JUMP : State()
        data object FALL : State()
        data object CROUCH : State()
        data object CROUCH_WALK : State()
    }

    data class AnimationParams(
        val state: State,
        val time: Float,
        val speed: Float,
        val isCrouching: Boolean,
        val isJumping: Boolean,
        val isFalling: Boolean,
        val movementIntensity: Float
    )

    fun animate(model: SkeletalModel, params: AnimationParams) {
        model.reset()

        when (params.state) {
            is State.IDLE -> idle(model, params.time)
            is State.WALK -> walk(model, params.time, params.speed, params.movementIntensity)
            is State.SPRINT -> sprint(model, params.time, params.speed, params.movementIntensity)
            is State.JUMP -> jump(model)
            is State.FALL -> fall(model, params.time)
            is State.CROUCH -> crouch(model)
            is State.CROUCH_WALK -> crouchWalk(model, params.time, params.speed, params.movementIntensity)
        }
    }

    private fun idle(m: SkeletalModel, t: Float) {
        val b = sin(t * 2f) * 0.015f
        m.spine.animRot.x = b
        m.chest.animRot.x = b * 0.5f
        m.head.animRot.y = sin(t * 0.8f) * 0.05f
    }

    private fun walk(m: SkeletalModel, t: Float, speed: Float, intensity: Float) {
        val c = t * speed * 4f
        val s = 0.4f * intensity
        m.spine.animRot.x = 0.12f * intensity
        m.leftLeg.animRot.x = sin(c) * s
        m.rightLeg.animRot.x = -sin(c) * s
        m.leftArm.animRot.x = -sin(c) * s * 0.7f
        m.rightArm.animRot.x = sin(c) * s * 0.7f
    }

    private fun sprint(m: SkeletalModel, t: Float, speed: Float, intensity: Float) {
        val c = t * speed * 6f
        val s = 0.7f * intensity
        m.spine.animRot.x = 0.35f * intensity
        m.leftLeg.animRot.x = sin(c) * s
        m.rightLeg.animRot.x = -sin(c) * s
        m.leftArm.animRot.x = -sin(c) * s * 1.1f - 0.4f
        m.rightArm.animRot.x = sin(c) * s * 1.1f - 0.4f
    }

    private fun jump(m: SkeletalModel) {
        m.leftLeg.animRot.x = -0.4f
        m.rightLeg.animRot.x = -0.4f
        m.leftArm.animRot.x = -1.0f
        m.rightArm.animRot.x = -1.0f
    }

    private fun fall(m: SkeletalModel, t: Float) {
        val sh = sin(t * 0.015f) * 0.15f
        m.spine.animRot.x = -0.2f
        m.leftLeg.animRot.x = -0.2f + sh
        m.rightLeg.animRot.x = -0.2f - sh
        m.leftArm.animRot.x = -0.4f
        m.rightArm.animRot.x = -0.4f
        m.leftArm.animRot.z = 0.7f
        m.rightArm.animRot.z = -0.7f
    }

    private fun crouch(m: SkeletalModel) {
        val c = 0.55f
        m.spine.animRot.x = c
        m.leftLeg.animRot.x = -c
        m.rightLeg.animRot.x = -c
        m.leftArm.animRot.x = -0.4f
        m.rightArm.animRot.x = -0.4f
    }

    private fun crouchWalk(m: SkeletalModel, t: Float, speed: Float, intensity: Float) {
        val c = t * speed * 4f
        val s = 0.25f * intensity
        val cr = 0.45f
        m.spine.animRot.x = cr + sin(c * 2f) * 0.03f * intensity
        m.leftLeg.animRot.x = -cr + sin(c) * s
        m.rightLeg.animRot.x = -cr - sin(c) * s
        m.leftArm.animRot.x = -0.35f - sin(c) * s * 0.5f
        m.rightArm.animRot.x = -0.35f + sin(c) * s * 0.5f
    }

    fun draw(model: SkeletalModel) = model.draw()
}
