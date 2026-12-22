package game.shared

/**
 * Простые ранения героя. Два независимых состояния: нога и рука.
 * Повторное ранение той же конечности обновляет срок и не складывает штраф,
 * поэтому герой не оказывается обездвиженным.
 * Кровотечение живёт на той же конечности отдельно и не совмещается с раной.
 */
enum class WoundKind { LEG, ARM }

data class Wounds(
    val legSeconds: Float = 0f,
    val armSeconds: Float = 0f,
    val legBleedSeconds: Float = 0f,
    val armBleedSeconds: Float = 0f,
    val legBleedRate: Float = 0f,
    val armBleedRate: Float = 0f,
) {
    val hasLeg: Boolean get() = legSeconds > EXPIRE_EPSILON
    val hasArm: Boolean get() = armSeconds > EXPIRE_EPSILON
    val hasLegBleed: Boolean get() = legBleedSeconds > EXPIRE_EPSILON
    val hasArmBleed: Boolean get() = armBleedSeconds > EXPIRE_EPSILON
    val active: Boolean get() = hasLeg || hasArm
    val bleeding: Boolean get() = hasLegBleed || hasArmBleed
    val afflicted: Boolean get() = active || bleeding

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
    const val LIGHT_BLEED = 0.25f
    const val HEAVY_BLEED = 0.60f
    const val BLEED_CHANCE_TRIAL = 0.18f
    const val BLEED_CHANCE_TRAINED = 0.16f
    const val BLEED_CHANCE_ADEPT = 0.14f
    const val BLEED_CHANCE_MASTERY_GATE = 0.12f
    const val BLEED_CHANCE_MASTERY = 0.10f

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

    fun bleedChance(progress: CharacterProgress): Float {
        val level = progress.skillLevel(Skill.HARDINESS)
        return when {
            level >= 100 -> BLEED_CHANCE_MASTERY
            level >= 75 -> BLEED_CHANCE_MASTERY_GATE
            level >= 50 -> BLEED_CHANCE_ADEPT
            level >= 25 -> BLEED_CHANCE_TRAINED
            else -> BLEED_CHANCE_TRIAL
        }
    }

    fun bleedDuration(progress: CharacterProgress): Float {
        val level = progress.skillLevel(Skill.HARDINESS).coerceIn(0, 100)
        return BASE_DURATION_SECONDS * (1f - 0.004f * level)
    }

    fun bleedRate(damage: Int): Float =
        if (damage >= LIGHT_DAMAGE) HEAVY_BLEED else LIGHT_BLEED

    fun bleedPerSecond(wounds: Wounds): Float {
        var rate = 0f
        if (wounds.hasLegBleed) rate += wounds.legBleedRate
        if (wounds.hasArmBleed) rate += wounds.armBleedRate
        return rate
    }

    fun tickRate(progress: CharacterProgress): Float =
        if (progress.skillStage(Skill.HARDINESS) == SkillStage.MASTERY) 0.85f else 1f

    fun tick(wounds: Wounds, dt: Float, progress: CharacterProgress): Wounds {
        if (!wounds.afflicted || dt <= 0f) return wounds
        val woundStep = dt * tickRate(progress)
        fun left(seconds: Float, step: Float) = (seconds - step).coerceAtLeast(0f)
        val legBleed = left(wounds.legBleedSeconds, dt)
        val armBleed = left(wounds.armBleedSeconds, dt)
        return wounds.copy(
            legSeconds = left(wounds.legSeconds, woundStep),
            armSeconds = left(wounds.armSeconds, woundStep),
            legBleedSeconds = legBleed,
            armBleedSeconds = armBleed,
            legBleedRate = if (legBleed > Wounds.EXPIRE_EPSILON) wounds.legBleedRate else 0f,
            armBleedRate = if (armBleed > Wounds.EXPIRE_EPSILON) wounds.armBleedRate else 0f,
        )
    }

    /** Целые единицы здоровья и остаток доли. Броня кровь не гасит. */
    fun drain(wounds: Wounds, dt: Float, carry: Float): Pair<Int, Float> {
        if (!wounds.bleeding || dt <= 0f) return 0 to carry
        val total = carry + bleedPerSecond(wounds) * dt
        val whole = total.toInt()
        return whole to (total - whole)
    }

    fun apply(current: Wounds, kind: WoundKind, progress: CharacterProgress): Wounds {
        val seconds = duration(progress)
        return when (kind) {
            WoundKind.LEG -> current.copy(
                legSeconds = maxOf(current.legSeconds, seconds),
                legBleedSeconds = 0f,
                legBleedRate = 0f,
            )
            WoundKind.ARM -> current.copy(
                armSeconds = maxOf(current.armSeconds, seconds),
                armBleedSeconds = 0f,
                armBleedRate = 0f,
            )
        }
    }

    fun applyBleed(current: Wounds, kind: WoundKind, damage: Int, progress: CharacterProgress): Wounds {
        val open = when (kind) {
            WoundKind.LEG -> !current.hasLeg
            WoundKind.ARM -> !current.hasArm
        }
        val target = when {
            open -> kind
            kind == WoundKind.LEG && !current.hasArm -> WoundKind.ARM
            kind == WoundKind.ARM && !current.hasLeg -> WoundKind.LEG
            else -> return current
        }
        val seconds = bleedDuration(progress)
        val rate = bleedRate(damage)
        return when (target) {
            WoundKind.LEG -> current.copy(
                legBleedSeconds = maxOf(current.legBleedSeconds, seconds),
                legBleedRate = maxOf(current.legBleedRate, rate),
            )
            WoundKind.ARM -> current.copy(
                armBleedSeconds = maxOf(current.armBleedSeconds, seconds),
                armBleedRate = maxOf(current.armBleedRate, rate),
            )
        }
    }

    fun consider(
        damage: Int,
        current: Wounds,
        progress: CharacterProgress,
        chanceRoll: Float,
        kindRoll: Float,
        bleedRoll: Float = 1f,
        bleedKindRoll: Float = 0f,
    ): Wounds {
        if (damage <= 0) return current
        if (chanceRoll < chance(damage, progress)) {
            val kind = if (kindRoll < 0.5f) WoundKind.LEG else WoundKind.ARM
            return apply(current, kind, progress)
        }
        if (bleedRoll >= bleedChance(progress)) return current
        val kind = if (bleedKindRoll < 0.5f) WoundKind.LEG else WoundKind.ARM
        return applyBleed(current, kind, damage, progress)
    }

    fun speedFactor(wounds: Wounds): Float =
        if (wounds.hasLeg) LEG_SPEED.coerceAtLeast(MIN_SPEED) else 1f

    fun maxHorizontalSpeed(wounds: Wounds): Float =
        WorldCollision.MAX_HORIZONTAL_SPEED * speedFactor(wounds)

    fun pistolSpread(base: Float, wounds: Wounds): Float =
        if (wounds.hasArm) base * ARM_SPREAD else base

    fun swordHits(wounds: Wounds, roll: Float): Boolean =
        !wounds.hasArm || roll >= ARM_MISS

    fun treat(wounds: Wounds): Wounds = if (wounds.afflicted) Wounds.NONE else wounds

    fun notebookLines(wounds: Wounds): List<String> = buildList {
        if (wounds.hasLeg) add("Нога ранена: шаг короче, ещё ${wounds.legSeconds.toInt()} с")
        if (wounds.hasArm) add("Рука ранена: удар и выстрел неверны, ещё ${wounds.armSeconds.toInt()} с")
        if (wounds.hasLegBleed) add("Нога кровоточит: ещё ${wounds.legBleedSeconds.toInt()} с")
        if (wounds.hasArmBleed) add("Рука кровоточит: ещё ${wounds.armBleedSeconds.toInt()} с")
        if (isEmpty()) add("Тело цело: ранений нет")
    }

    fun notice(before: Wounds, after: Wounds): String? = when {
        !before.hasLeg && after.hasLeg && !before.hasArm && after.hasArm ->
            "Ранения: нога хромает, рука дрожит"
        !before.hasLeg && after.hasLeg -> "Ранена нога: шаг стал короче"
        !before.hasArm && after.hasArm -> "Ранена рука: удар и выстрел менее верны"
        !before.hasLegBleed && after.hasLegBleed && !before.hasArmBleed && after.hasArmBleed ->
            "Кровь идёт из ноги и руки"
        !before.hasLegBleed && after.hasLegBleed -> "Кровь идёт из ноги"
        !before.hasArmBleed && after.hasArmBleed -> "Кровь идёт из руки"
        before.afflicted && !after.afflicted -> "Раны перевязаны"
        else -> null
    }
}
