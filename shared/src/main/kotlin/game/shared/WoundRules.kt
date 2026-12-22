package game.shared

/**
 * Простые ранения героя. Два независимых состояния: нога и рука.
 * Повторное ранение той же конечности обновляет срок и не складывает штраф,
 * поэтому герой не оказывается обездвиженным.
 */
enum class WoundKind { LEG, ARM }

data class Wounds(
    val legSeconds: Float = 0f,
    val armSeconds: Float = 0f,
) {
    val hasLeg: Boolean get() = legSeconds > EXPIRE_EPSILON
    val hasArm: Boolean get() = armSeconds > EXPIRE_EPSILON
    val active: Boolean get() = hasLeg || hasArm

    companion object {
        const val EXPIRE_EPSILON = 0.05f
        val NONE = Wounds()
    }
}

object WoundRules {
    const val BASE_DURATION_SECONDS = 48f
    const val LEG_SPEED = 0.68f
    const val MIN_SPEED = 0.55f
    const val ARM_SPREAD = 1.55f
    const val ARM_MISS = 0.22f
    const val LIGHT_DAMAGE = 8
    const val LIGHT_CHANCE = 0.18f
    const val HEAVY_CHANCE = 0.42f
    const val MIN_CHANCE = 0.08f

    fun chance(damage: Int, progress: CharacterProgress): Float {
        val base = if (damage >= LIGHT_DAMAGE) HEAVY_CHANCE else LIGHT_CHANCE
        val reduction = when (progress.skillStage(Skill.HARDINESS)) {
            SkillStage.TRIAL -> 0f
            SkillStage.TRAINED -> 0.06f
            SkillStage.ADEPT -> 0.12f
            SkillStage.MASTERY -> 0.18f
        }
        return (base - reduction).coerceAtLeast(MIN_CHANCE)
    }

    fun duration(progress: CharacterProgress): Float {
        val factor = when (progress.skillStage(Skill.HARDINESS)) {
            SkillStage.TRIAL -> 1f
            SkillStage.TRAINED -> 0.88f
            SkillStage.ADEPT -> 0.76f
            SkillStage.MASTERY -> 0.64f
        }
        return BASE_DURATION_SECONDS * factor
    }

    fun tickRate(progress: CharacterProgress): Float =
        if (progress.skillStage(Skill.HARDINESS) == SkillStage.MASTERY) 0.85f else 1f

    fun tick(wounds: Wounds, dt: Float, progress: CharacterProgress): Wounds {
        if (!wounds.active || dt <= 0f) return wounds
        val step = dt * tickRate(progress)
        return Wounds(
            (wounds.legSeconds - step).coerceAtLeast(0f),
            (wounds.armSeconds - step).coerceAtLeast(0f),
        )
    }

    fun apply(current: Wounds, kind: WoundKind, progress: CharacterProgress): Wounds {
        val seconds = duration(progress)
        return when (kind) {
            WoundKind.LEG -> current.copy(legSeconds = maxOf(current.legSeconds, seconds))
            WoundKind.ARM -> current.copy(armSeconds = maxOf(current.armSeconds, seconds))
        }
    }

    fun consider(
        damage: Int,
        current: Wounds,
        progress: CharacterProgress,
        chanceRoll: Float,
        kindRoll: Float,
    ): Wounds {
        if (damage <= 0 || chanceRoll >= chance(damage, progress)) return current
        val kind = if (kindRoll < 0.5f) WoundKind.LEG else WoundKind.ARM
        return apply(current, kind, progress)
    }

    fun speedFactor(wounds: Wounds): Float =
        if (wounds.hasLeg) LEG_SPEED.coerceAtLeast(MIN_SPEED) else 1f

    fun maxHorizontalSpeed(wounds: Wounds): Float =
        WorldCollision.MAX_HORIZONTAL_SPEED * speedFactor(wounds)

    fun pistolSpread(base: Float, wounds: Wounds): Float =
        if (wounds.hasArm) base * ARM_SPREAD else base

    fun swordHits(wounds: Wounds, roll: Float): Boolean =
        !wounds.hasArm || roll >= ARM_MISS

    fun treat(wounds: Wounds): Wounds = if (wounds.active) Wounds.NONE else wounds

    fun notebookLines(wounds: Wounds): List<String> = buildList {
        if (wounds.hasLeg) add("Нога ранена: шаг короче, ещё ${wounds.legSeconds.toInt()} с")
        if (wounds.hasArm) add("Рука ранена: удар и выстрел неверны, ещё ${wounds.armSeconds.toInt()} с")
        if (isEmpty()) add("Тело цело: ранений нет")
    }

    fun notice(before: Wounds, after: Wounds): String? = when {
        !before.hasLeg && after.hasLeg && !before.hasArm && after.hasArm ->
            "Ранения: нога хромает, рука дрожит"
        !before.hasLeg && after.hasLeg -> "Ранена нога: шаг стал короче"
        !before.hasArm && after.hasArm -> "Ранена рука: удар и выстрел менее верны"
        before.active && !after.active -> "Раны перевязаны"
        else -> null
    }
}
