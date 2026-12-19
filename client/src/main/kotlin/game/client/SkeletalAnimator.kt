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
        val sh = sin(t * 7f) * 0.15f
        m.spine.animRot.x = -0.2f
        m.leftLeg.animRot.x = -0.2f + sh
        m.rightLeg.animRot.x = -0.2f - sh
        m.leftArm.animRot.x = -0.4f
        m.rightArm.animRot.x = -0.4f
        m.leftArm.animRot.z = 0.7f
        m.rightArm.animRot.z = -0.7f
    }

    private fun crouch(m: SkeletalModel) {
        m.root.animPos.y = -0.12f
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
        m.root.animPos.y = -0.10f
        val cr = 0.45f
        m.spine.animRot.x = cr + sin(c * 2f) * 0.03f * intensity
        m.leftLeg.animRot.x = -cr + sin(c) * s
        m.rightLeg.animRot.x = -cr - sin(c) * s
        m.leftArm.animRot.x = -0.35f - sin(c) * s * 0.5f
        m.rightArm.animRot.x = -0.35f + sin(c) * s * 0.5f
    }

    // Angles in degrees. Blade pitch is measured from upright towards +Z.
    private data class Pose(val shoulder: Float, val elbow: Float, val pitch: Float,
                            val bank: Float, val turn: Float, val lean: Float)
    private val guard = Pose(12f, 42f, 45f, 29f, -6f, 0f)
    private val cuts = listOf(
        listOf(guard, Pose(110f, 48f, -18f, 9f, -15f, -7f),
            Pose(77f, 14f, 84f, 0f, 9f, 8f), Pose(33f, 16f, 131f, 0f, 16f, 12f), guard),
        listOf(guard, Pose(105f, 48f, -6f, 55f, -24f, -5f),
            Pose(74f, 15f, 86f, 48f, 13f, 6f), Pose(39f, 24f, 136f, 52f, 36f, 10f), guard),
        listOf(guard, Pose(23f, 25f, 134f, 53f, 34f, 13f),
            Pose(70f, 12f, 91f, 47f, 9f, 3f), Pose(111f, 29f, 8f, 39f, -27f, -8f), guard),
    )
    private const val RAD = 0.017453293f

    private val lowGuard = Pose(30f, 31f, 127f, 48f, 37f, 11f)

    fun attack(model: SkeletalModel, progress: Float, stage: Int = 1,
               linkedFromPrevious: Boolean = false, linking: Boolean = false) {
        val frames = cuts[(stage - 1).coerceIn(0,2)]
        val i = when {
            progress < 0.29f -> 0
            progress < 0.5f -> 1
            progress < 0.68f -> 2
            else -> 3
        }
        val t = when (i) {
            0 -> progress / 0.29f
            1 -> (progress - 0.29f) / 0.21f
            2 -> (progress - 0.5f) / 0.18f
            else -> (progress - 0.68f) / 0.32f
        }.coerceIn(0f,1f)
        val weight = when (i) {
            1 -> t*t
            2 -> t*(2f-t)
            else -> t*t*(3f-2f*t)
        }
        val a = if (i == 0 && linkedFromPrevious) lowGuard else frames[i]
        val b = if (i == 3 && linking) lowGuard else frames[i+1]
        fun angle(from: Float, to: Float) = (from + (to-from)*weight)*RAD
        val turn = angle(a.turn,b.turn)
        val lean = angle(a.lean,b.lean)
        val rest = when {
            i == 0 && !linkedFromPrevious -> 1f-weight
            i == 3 && !linking -> weight
            else -> 0f
        }
        val arm = angle(a.shoulder,b.shoulder) - model.rightArm.animRot.x*0.13f*rest
        val bend = angle(a.elbow,b.elbow)
        model.rightArm.animRot.set(-arm, 0f, -0.19f)
        model.elbow.animRot.x = -bend
        model.wrist.animRot.set(arm+bend, 0f, angle(a.bank,b.bank)+0.19f)
        model.blade.animRot.x = angle(a.pitch,b.pitch)
        model.blade.animRot.y = (76f-34f*rest)*RAD
        model.spine.animRot.y += turn
        model.spine.animRot.x += lean
        model.head.animRot.y -= turn*0.8f
        model.head.animRot.x -= lean*0.7f
        model.leftArm.animRot.x = model.leftArm.animRot.x*rest - (1f-rest)*0.6f + turn*0.55f
        model.leftArm.animRot.z += (1f-rest)*0.47f
    }

    fun draw(model: SkeletalModel, drawRightHand: (() -> Unit)? = null) = model.draw(drawRightHand)
}
