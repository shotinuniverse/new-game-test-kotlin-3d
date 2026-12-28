package game.client

import game.shared.Weapon
import game.shared.WorldRules
import game.shared.CombatStance
import kotlin.math.sin

object SkeletalAnimator {

    fun block(model: SkeletalModel) {
        model.nativeLocomotionClip = null
        model.spine.animRot.y = -0.18f
        model.head.animRot.y = 0.18f
        model.rightArm.animRot.set(-0.78f,0f,0.12f)
        model.elbow.animRot.x = -1.66f
        model.wrist.animRot.set(2.44f,0f,-1.14f)
        model.blade.animRot.set(0.14f,0.42f,0f)
        model.leftArm.animRot.set(-0.35f,0.12f,0.08f)
        model.leftElbow.animRot.x = -1.5f
    }

    /**
     * Заметная разница боевых стоек поверх обычной ходьбы и стойки с оружием.
     * [freeArms] разрешает менять руки, только когда их не занимает взмах, блок,
     * перезарядка или парирование; корпус и ноги читаются всегда.
     */
    fun stance(model: SkeletalModel, stance: CombatStance, freeArms: Boolean) {
        if (stance != CombatStance.NEUTRAL) model.nativeLocomotionClip = null
        when (stance) {
            CombatStance.NEUTRAL -> Unit
            CombatStance.AGGRESSIVE -> {
                // Корпус подаётся вперёд, вес на передней ноге, свободная рука раскрыта.
                model.root.animPos.y -= 0.035f
                model.root.animPos.z += 0.055f
                model.spine.animRot.x += 0.15f
                model.head.animRot.x -= 0.11f
                model.leftLeg.animRot.x -= 0.12f
                model.leftKnee.animRot.x += 0.18f
                model.rightLeg.animRot.x += 0.12f
                model.rightKnee.animRot.x += 0.16f
                model.leftFoot.animRot.x -= 0.10f
                model.rightFoot.animRot.x -= 0.10f
                model.leftArm.animRot.z += 0.16f
                if (freeArms) {
                    model.leftArm.animRot.x -= 0.58f
                    model.leftElbow.animRot.x -= 0.55f
                    model.rightArm.animRot.x -= 0.30f
                    model.elbow.animRot.x += 0.48f
                    model.wrist.animRot.x += 0.24f
                    model.blade.animRot.x -= 0.28f
                    model.blade.animRot.y -= 0.22f
                }
            }
            CombatStance.DEFENSIVE -> {
                // Ниже цент тяжести, корпус развёрнут боком, клинок поднят к груди.
                model.root.animPos.y -= 0.08f
                model.spine.animRot.x += 0.06f
                model.spine.animRot.y -= 0.27f
                model.head.animRot.y += 0.25f
                model.leftLeg.animRot.x -= 0.19f
                model.leftKnee.animRot.x += 0.30f
                model.leftFoot.animRot.x -= 0.15f
                model.rightLeg.animRot.x += 0.17f
                model.rightKnee.animRot.x += 0.26f
                model.rightFoot.animRot.x -= 0.15f
                model.leftArm.animRot.z -= 0.10f
                if (freeArms) {
                    model.leftArm.animRot.x -= 0.72f
                    model.leftElbow.animRot.x -= 0.88f
                    model.rightArm.animRot.x -= 0.25f
                    model.elbow.animRot.x -= 0.34f
                    model.wrist.animRot.x += 0.30f
                    model.blade.animRot.x += 0.26f
                    model.blade.animRot.y += 0.18f
                }
            }
        }
    }

    sealed class State {
        data object IDLE : State()
        data object WALK : State()
        data object SPRINT : State()
        data object JUMP : State()
        data object FALL : State()
        data object CROUCH : State()
        data object CROUCH_WALK : State()
    }

    /**
     * Посадка в седле: колени разведены и согнуты, корпус держит равновесие,
     * руки собраны на поводьях. На галопе всадник подаётся вперёд и повторяет
     * толчок лошади, в прыжке привстаёт над седлом.
     */
    fun ride(m: SkeletalModel, phase: Float, galloping: Boolean, speed: Float, airborne: Boolean) {
        m.reset()
        val motion = speed.coerceIn(0f, 1f)
        val bounce = if (airborne) 0f else
            sin(phase * if (galloping) 2f else 1f) * (if (galloping) 0.045f else 0.018f) * motion
        m.root.animPos.y = bounce * .32f + (if (airborne) .035f else 0f)
        m.root.animPos.z = if (galloping) 0.035f * motion else 0f
        m.spine.animRot.x = 0.11f + (if (galloping) 0.22f else 0.025f) * motion +
            (if (airborne) -0.07f else bounce * 0.35f)
        m.spine.animRot.z = sin(phase) * 0.035f * motion
        m.spine.animRot.y = -sin(phase) * 0.025f * motion
        m.head.animRot.x = -m.spine.animRot.x * 0.72f - 0.03f
        m.head.animRot.y = -m.spine.animRot.y
        m.head.animRot.z = -m.spine.animRot.z * 0.5f

        // Руки держат поводья перед лукой; на галопе они чуть подрагивают в такт.
        m.leftArm.animRot.set(-0.72f - bounce * 0.8f, 0f, -0.10f)
        m.leftElbow.animRot.x = -0.62f - bounce * 0.45f
        m.rightArm.animRot.set(-0.72f - bounce * 0.8f, 0f, 0.30f)
        m.elbow.animRot.x = -0.62f - bounce * 0.45f
        m.wrist.animRot.x = 0.32f

        // Бёдра вынесены вперёд, голени согнуты и охватывают бока лошади.
        m.leftLeg.animPos.x = -0.16f
        m.rightLeg.animPos.x = 0.16f
        m.leftLeg.animRot.x = -0.73f + bounce * 0.5f
        m.leftLeg.animRot.z = -0.80f
        m.leftKnee.animRot.x = 0.94f
        m.leftFoot.animRot.x = -0.21f
        m.rightLeg.animRot.x = -0.73f + bounce * 0.5f
        m.rightLeg.animRot.z = 0.80f
        m.rightKnee.animRot.x = 0.94f
        m.rightFoot.animRot.x = -0.21f
    }

    fun animate(m: SkeletalModel, state: State, phase: Float, crouch: Float, landing: Float = 0f,
                rise: Float = if (state == State.JUMP) 1f else 0f, legWounded: Boolean = false) {
        m.reset()
        m.nativeLocomotionPhase = phase
        val limpWalk = legWounded && (state == State.WALK || state == State.SPRINT)
        m.nativeLocomotionClip = if (!limpWalk) {
            when (state) {
                is State.IDLE -> "Idle"
                is State.WALK -> "Walk"
                is State.SPRINT -> "Sprint"
                is State.CROUCH -> "Squat"
                is State.CROUCH_WALK -> "CrouchWalk"
                is State.JUMP, is State.FALL -> "Jump"
                else -> null
            }
        } else null
        val run = state == State.SPRINT
        val moving = run || state == State.WALK || state == State.CROUCH_WALK
        val stride = if (moving) sin(phase) else 0f
        val swing = if (moving) kotlin.math.cos(phase) else 0f
        val bend = crouch * 0.84f + landing * 0.39f
        val reach = (if (run) 0.78f else 0.48f) * (1f - crouch * 0.52f)
        m.root.animPos.y = -0.455f * (1f - kotlin.math.cos(bend)) +
            (if (run) swing * swing * 0.058f else 0f) - stride * stride * 0.047f - landing * 0.018f
        m.spine.animRot.x = bend * 0.59f + when {
            run -> 0.29f
            moving -> 0.09f
            else -> sin(phase * 2f) * 0.018f
        }
        m.spine.animRot.y = -stride * (if (run) 0.21f else 0.12f)
        m.spine.animRot.z = swing * 0.045f
        m.head.animRot.y = -m.spine.animRot.y
        m.head.animRot.x = -m.spine.animRot.x * 0.78f
        m.leftArm.animRot.z = 0.12f
        m.leftArm.animRot.x = -stride * reach + if (run) 0.43f else 0.09f
        m.leftElbow.animRot.x = if (run) -1.32f else -0.29f - bend * 0.55f
        m.rightArm.animRot.x = stride * reach
        fun step(thigh: Bone, knee: Bone, ankle: Bone, side: Float) {
            val lift = (-swing * side).coerceAtLeast(0f) * (if (run) 1.36f else 0.73f)
            thigh.animRot.x = stride * side * reach - bend - lift * 0.38f
            knee.animRot.x = 2f * bend + lift
            ankle.animRot.x = -thigh.animRot.x - knee.animRot.x + lift * 0.55f
        }
        step(m.leftLeg, m.leftKnee, m.leftFoot, 1f)
        step(m.rightLeg, m.rightKnee, m.rightFoot, -1f)
        if (legWounded && (state == State.WALK || state == State.SPRINT)) {
            limp(m, phase, run)
        }
        if (state == State.JUMP || state == State.FALL) {
            m.root.animPos.y = 0f
            m.spine.animRot.x = -0.08f + rise * 0.27f
            m.head.animRot.x = -m.spine.animRot.x
            m.leftLeg.animRot.x = -0.46f - rise * 0.71f
            m.leftKnee.animRot.x = 0.52f + rise * 0.86f
            m.rightLeg.animRot.x = 0.12f
            m.rightKnee.animRot.x = 0.31f + rise * 0.62f
            m.leftFoot.animRot.x = -0.16f
            m.rightFoot.animRot.x = -0.21f
            m.leftArm.animRot.z = 0.94f - rise * 0.51f
            m.leftArm.animRot.x = -0.67f
        }
    }

    /** Выбранный эскиз: герой бережёт левую ногу при ходьбе и беге. */
    private fun limp(m: SkeletalModel, phase: Float, run: Boolean) {
        val stride = sin(phase)
        val contact = (1f + kotlin.math.cos(phase)) * 0.5f
        m.leftLeg.animRot.x *= 0.52f
        m.leftKnee.animRot.x *= 0.60f
        m.leftFoot.animRot.x = -m.leftLeg.animRot.x - m.leftKnee.animRot.x * 0.45f
        m.root.animPos.y -= contact * if (run) 0.045f else 0.035f
        m.root.animPos.x += stride * 0.022f
        m.spine.animRot.z += 0.12f + contact * 0.13f
        m.spine.animRot.x += contact * if (run) 0.10f else 0.055f
        m.head.animRot.z -= m.spine.animRot.z * 0.5f
        m.rightArm.animRot.x += stride * 0.12f
        m.leftArm.animRot.z += 0.10f
    }

    /**
     * Короткий рывок уклонения. [progress] идёт от 0 к 1 за время манёвра;
     * [forward] — +1 вперёд, −1 назад (шаг по умолчанию), [strafe] — вбок.
     * Поза накладывается поверх ходьбы или бега: ниже центр тяжести, корпус
     * подаётся вперёд и в сторону рывка, ноги в выпаде, свободная рука — для равновесия.
     */
    fun dodge(model: SkeletalModel, progress: Float, forward: Float, strafe: Float) {
        model.nativeLocomotionClip = null
        val arc = sin(progress.coerceIn(0f, 1f) * kotlin.math.PI.toFloat())
        if (arc <= 0f) return
        model.root.animPos.y -= 0.17f * arc
        model.root.animPos.x += strafe * 0.04f * arc
        model.spine.animRot.x += (0.2f + forward * 0.12f) * arc
        model.spine.animRot.z -= strafe * 0.32f * arc
        model.spine.animRot.y += -strafe * 0.28f * arc
        model.head.animRot.x -= (0.08f + forward * 0.05f) * arc
        model.head.animRot.y += strafe * 0.22f * arc
        model.leftKnee.animRot.x += 0.58f * arc
        model.rightKnee.animRot.x += 0.58f * arc
        model.leftLeg.animRot.x -= 0.32f * arc
        model.rightLeg.animRot.x -= 0.32f * arc
        model.leftFoot.animRot.x -= 0.24f * arc
        model.rightFoot.animRot.x -= 0.24f * arc
        if (forward >= 0f) {
            model.leftLeg.animRot.x -= 0.34f * forward * arc
            model.leftKnee.animRot.x += 0.18f * forward * arc
            model.rightLeg.animRot.x += 0.3f * forward * arc
            model.rightKnee.animRot.x += 0.16f * forward * arc
        } else {
            val back = -forward
            model.rightLeg.animRot.x += 0.34f * back * arc
            model.rightKnee.animRot.x += 0.18f * back * arc
            model.leftLeg.animRot.x -= 0.18f * back * arc
            model.leftKnee.animRot.x += 0.22f * back * arc
        }
        if (strafe != 0f) {
            model.leftLeg.animRot.z += strafe * 0.38f * arc
            model.rightLeg.animRot.z += strafe * 0.26f * arc
            model.leftFoot.animRot.z -= strafe * 0.12f * arc
            model.rightFoot.animRot.z -= strafe * 0.12f * arc
        }
        model.leftArm.animRot.z += (0.45f + strafe * 0.2f) * arc
        model.leftArm.animRot.x -= 0.3f * arc
        model.leftElbow.animRot.x -= 0.25f * arc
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
        model.nativeLocomotionClip = null
        val frames = cuts[(stage - 1).coerceIn(0,2)]
        val i = when {
            progress < WorldRules.SWORD_WINDUP_FRACTION -> 0
            progress < WorldRules.SWORD_CONTACT_FRACTION -> 1
            progress < WorldRules.SWORD_LINK_FRACTION -> 2
            else -> 3
        }
        val t = when (i) {
            0 -> progress / WorldRules.SWORD_WINDUP_FRACTION
            1 -> (progress - WorldRules.SWORD_WINDUP_FRACTION) /
                (WorldRules.SWORD_CONTACT_FRACTION - WorldRules.SWORD_WINDUP_FRACTION)
            2 -> (progress - WorldRules.SWORD_CONTACT_FRACTION) /
                (WorldRules.SWORD_LINK_FRACTION - WorldRules.SWORD_CONTACT_FRACTION)
            else -> (progress - WorldRules.SWORD_LINK_FRACTION) / (1f - WorldRules.SWORD_LINK_FRACTION)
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

    /** Visible body motion for the five one-handed skill thresholds. */
    fun swordAttack(model: SkeletalModel, progress: Float, skill: Int, stage: Int = 1,
                    linkedFromPrevious: Boolean = false, linking: Boolean = false) {
        attack(model, progress, stage, linkedFromPrevious, linking)
        fun pulse(t: Float, from: Float, peak: Float, to: Float): Float {
            if (t <= from || t >= to) return 0f
            val u = if (t < peak) (t - from) / (peak - from) else (to - t) / (to - peak)
            return u * u * (3f - 2f * u)
        }
        val level = when {
            skill >= 100 -> 4
            skill >= 75 -> 3
            skill >= 50 -> 2
            skill >= 25 -> 1
            else -> 0
        }
        val hip = if (level == 0) pulse(progress, 0.32f, 0.67f, 1f) else pulse(progress, 0.08f, 0.44f, 0.91f)
        val shoulder = if (level == 0) pulse(progress, 0.42f, 0.74f, 1f) else pulse(progress, 0.16f, 0.51f, 0.96f)
        val loading = pulse(progress, 0.01f, 0.23f, 0.53f)
        val follow = pulse(progress, 0.35f, 0.69f, 1f)
        val strength = floatArrayOf(0.20f, 0.34f, 0.46f, 0.57f, 0.64f)[level]
        // The rising third cut turns back in the opposite direction.
        val direction = if (stage == 3) -1f else 1f
        val turn = direction * strength
        model.root.animRot.y += turn * hip - direction * 0.13f * loading
        model.leftLeg.animRot.y -= turn * hip * 0.70f
        model.rightLeg.animRot.y -= turn * hip * 0.70f
        model.spine.animRot.y += turn * 0.45f * shoulder
        model.head.animRot.y -= turn * 0.38f * shoulder
        model.root.animPos.z += if (level == 0) follow * 0.045f else hip * (0.035f + 0.009f * level)
        model.root.animPos.y -= hip * 0.022f
        model.rightLeg.animRot.x -= hip * 0.18f
        model.rightKnee.animRot.x += hip * 0.30f
        model.rightFoot.animRot.x -= hip * 0.12f
        model.leftLeg.animRot.x += hip * 0.10f
        model.leftKnee.animRot.x += hip * 0.14f
        model.leftFoot.animRot.x -= hip * 0.24f
        model.leftArm.animRot.x -= shoulder * (0.12f + level * 0.05f)
        model.spine.animRot.x += if (level == 0) follow * 0.17f else shoulder * 0.06f
        if (level == 4) {
            val stance = pulse(progress, 0.01f, 0.43f, 0.98f)
            model.root.animPos.y -= stance * 0.065f
            model.leftLeg.animRot.z -= stance * 0.20f
            model.rightLeg.animRot.z += stance * 0.20f
            model.leftFoot.animRot.z += stance * 0.20f
            model.rightFoot.animRot.z -= stance * 0.20f
            model.leftKnee.animRot.x += stance * 0.22f
            model.rightKnee.animRot.x += stance * 0.26f
            model.leftFoot.animRot.x -= stance * 0.22f
            model.rightFoot.animRot.x -= stance * 0.26f
            model.spine.animRot.x += stance * 0.06f
        }
        if (level == 0) {
            model.rightArm.animRot.x -= loading * 0.20f
            model.spine.animRot.z += follow * 0.12f
        }
        if (stage == 2 || stage == 3) {
            // Shape each cut without moving either end of the linked pose.
            val swing = pulse(progress, 0f, 0.50f, 1f)
            val control = floatArrayOf(0.15f, 0.10f, 0.06f, 0.03f, 0.01f)[level]
            val extension = if (level >= 2) (level - 1) * 0.035f else 0f
            val armOffset = if (stage == 2) -(control + extension) * swing else (control - extension) * swing
            model.rightArm.animRot.x += armOffset
            model.wrist.animRot.x -= armOffset
            model.blade.animRot.z += direction * (0.06f + 0.025f * level) * swing
            model.spine.animRot.z += direction * (0.03f + 0.018f * level) * shoulder
        }
    }

    fun readyWeapon(
        model: SkeletalModel, weapon: Weapon, drawProgress: Float, reload: Boolean, recoil: Float,
        misfire: Float = 0f,
    ) {
        model.nativeLocomotionClip = null
        val t = drawProgress * drawProgress * (3f - 2f * drawProgress)
        if (weapon == Weapon.SWORD) {
            model.rightArm.animRot.x = 0.38f * (1f - t) + model.rightArm.animRot.x * t
            model.rightArm.animRot.z -= 0.8f * (1f - t)
            model.elbow.animRot.x -= 1.1f * (1f - t)
            model.blade.animRot.x += 1.7f * (1f - t)
            return
        }
        val shoulder = 0.28f * (1f - t) - (if (reload) 0.64f else 1.36f + recoil * 0.37f) * t
        val elbow = if (reload) -1.63f else -0.18f - (1f - t) * 0.95f
        model.rightArm.animRot.set(shoulder, 0f, -0.47f * (1f - t))
        model.elbow.animRot.x = elbow
        model.wrist.animRot.x = -shoulder - elbow - model.spine.animRot.x - recoil * 0.26f
        if (reload) {
            model.leftArm.animRot.set(-0.85f, -0.42f, 0.15f)
            model.leftElbow.animRot.x = -1.2f
        } else if (misfire > 0f) {
            // Курок сорвался впустую: ствол клюёт вниз и заваливается, а не вскидывается от отдачи.
            val hit = misfire.coerceIn(0f, 1f)
            model.rightArm.animRot.x += hit * 0.26f
            model.rightArm.animRot.z += hit * 0.22f
            model.elbow.animRot.x -= hit * 0.14f
            model.wrist.animRot.x += hit * 0.46f
            model.spine.animRot.z -= hit * 0.055f
        }
    }

    fun draw(model: SkeletalModel, drawRightHand: (() -> Unit)? = null) = model.draw(drawRightHand = drawRightHand)
}
