package game.shared

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Скрытность, обнаружение и скрытая атака со спины.
 * Общие правила сервера и одиночной игры: клиент не решает, заметили ли героя
 * и был ли удар неожиданным.
 *
 * Направление взгляда передаётся вектором (fx, fz), а не углом: у игрока и
 * крипов в разных подсистемах угол поворота считается по-разному, вектор же
 * однозначен. [dx], [dz] — смещение от наблюдателя к игроку.
 */
object StealthRules {
    /** В приседе враг видит героя только в переднем секторе ±60° от взгляда. */
    const val FRONT_ARC_COS = 0.5f
    /** В приседе героя замечают спереди во столько раз ближе. */
    const val CROUCH_VISIBILITY = 0.5f
    /** Присевшего со спины не замечают, пока он не подойдёт вплотную. */
    const val CROUCH_REAR_NOTICE = 0.75f
    /** Сколько враг помнит замеченного игрока, потеряв его из виду. */
    const val ALERT_MEMORY_SECONDS = 3f
    /** Скрытая атака — из сектора спины ±60° (угол от взгляда не меньше 120°). */
    const val BACK_ARC_COS = -0.5f

    /** Множитель скрытой атаки: база 1.5, ловкость и «Скрытность» усиливают, но не выше 2.5. */
    const val BACKSTAB_BASE = 1.5f
    const val BACKSTAB_DEXTERITY_STEP = 0.05f
    const val BACKSTAB_STEALTH_STEP = 0.005f
    const val BACKSTAB_MAX = 2.5f

    fun inFrontCone(fx: Float, fz: Float, dx: Float, dz: Float): Boolean {
        val length = hypot(fx, fz) * hypot(dx, dz)
        if (length < 1e-6f) return false
        return (fx * dx + fz * dz) / length >= FRONT_ARC_COS
    }

    /** Направление на атакующего лежит в секторе спины наблюдателя. */
    fun inBackArc(fx: Float, fz: Float, dx: Float, dz: Float): Boolean {
        val length = hypot(fx, fz) * hypot(dx, dz)
        if (length < 1e-6f) return false
        return (fx * dx + fz * dz) / length <= BACK_ARC_COS
    }

    /**
     * Заметит ли наблюдатель игрока. [range] — дальность обнаружения уже с
     * поправками на одежду, ловкость и «Скрытность» ([CharacterProgress.detectionRange]).
     * В полный рост героя слышно на всей дальности обнаружения, с какой бы
     * стороны он ни подходил: подкрасться можно только на приседе. В приседе
     * спереди враг видит его вдвое ближе, а сзади и сбоку выдают лишь шаги
     * вплотную.
     */
    fun notices(
        fx: Float, fz: Float, dx: Float, dz: Float, distance: Float, range: Float, crouching: Boolean,
    ): Boolean {
        if (distance <= 0f || range <= 0f) return false
        if (!crouching) return distance <= range
        if (inFrontCone(fx, fz, dx, dz)) return distance <= range * CROUCH_VISIBILITY
        return distance <= CROUCH_REAR_NOTICE
    }

    fun backstabMultiplier(dexterity: Int, stealthLevel: Int): Float =
        (BACKSTAB_BASE +
            BACKSTAB_DEXTERITY_STEP * (dexterity - 1).coerceAtLeast(0) +
            BACKSTAB_STEALTH_STEP * stealthLevel.coerceIn(0, 100)).coerceAtMost(BACKSTAB_MAX)

    fun backstabDamage(baseDamage: Int, dexterity: Int, stealthLevel: Int): Int =
        (baseDamage * backstabMultiplier(dexterity, stealthLevel)).roundToInt().coerceAtLeast(baseDamage)
}
