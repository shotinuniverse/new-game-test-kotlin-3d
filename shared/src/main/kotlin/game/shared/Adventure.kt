package game.shared

enum class SkillType { ACTIVE, PASSIVE, ULTIMATE }

enum class Skill(
    val title: String, val shortName: String, val kind: SkillType, val mana: Int,
    val cooldown: Float, val minimumLevel: Int, val power: Int, val range: Float = 0f,
) {
    FIREBALL("Огненный шар", "Огонь", SkillType.ACTIVE, 18, 4f, 1, 24, 12f),
    HEAL("Лечение", "Лечение", SkillType.ACTIVE, 22, 7f, 1, 32),
    SHIELD("Щит", "Щит", SkillType.ACTIVE, 20, 9f, 1, 30),
    ICE("Ледяной удар", "Лёд", SkillType.ACTIVE, 18, 5f, 2, 30, 9f),
    FOCUS("Сосредоточение", "Фокус", SkillType.PASSIVE, 0, 0f, 2, 4),
    GUARD("Стойкость", "Защита", SkillType.PASSIVE, 0, 0f, 3, 3),
    SURGE("Восстановление маны", "Мана", SkillType.ACTIVE, 0, 16f, 3, 36),
    METEOR("Метеор", "Метеор", SkillType.ULTIMATE, 48, 25f, 4, 65, 12f);

    val bit: Int get() = 1 shl ordinal
}

enum class QuestType { KILL, COLLECT, EXPLORE, TALK, STORY }
enum class QuestTarget { MERCHANT, CREEP, CHEST, OUTSKIRTS, INTRO }

data class QuestObjective(val type: QuestType, val target: QuestTarget, val count: Int, val text: String)

object FirstQuest {
    const val title = "Начало пути"
    const val GOLD = 75
    const val XP = 90
    val objectives = listOf(
        QuestObjective(QuestType.TALK, QuestTarget.MERCHANT, 1, "Поговори с торговцем"),
        QuestObjective(QuestType.KILL, QuestTarget.CREEP, 3, "Победи крипов"),
        QuestObjective(QuestType.TALK, QuestTarget.MERCHANT, 1, "Вернись к торговцу за наградой"),
    )
}

data class AdventureSnapshot(
    val mana: Float = 100f,
    val learned: Int = 0,
    val points: Int = 0,
    val shield: Int = 0,
    val questStep: Int = 0,
    val questCount: Int = 0,
    val cooldowns: List<Float> = List(Skill.entries.size) { 0f },
)

class AdventureState(
    var learned: Int = 0,
    var questStep: Int = 0,
    var questCount: Int = 0,
) {
    companion object {
        const val MAX_MANA = 100f
        const val SHIELD_SECONDS = 7f
    }

    var mana = MAX_MANA
        private set
    private var shield = 0
    private var shieldTime = 0f
    private val cooldowns = FloatArray(Skill.entries.size)

    fun knows(skill: Skill) = learned and skill.bit != 0
    fun points(level: Int) = (level + 2 - Integer.bitCount(learned)).coerceAtLeast(0)
    fun passive(skill: Skill): Int = if (knows(skill)) skill.power else 0

    fun learn(skill: Skill, level: Int): Boolean {
        if (knows(skill) || level < skill.minimumLevel || points(level) <= 0) return false
        learned = learned or skill.bit
        return true
    }

    fun tick(dt: Float) {
        mana = (mana + dt * (7f + passive(Skill.FOCUS))).coerceAtMost(MAX_MANA)
        for (i in cooldowns.indices) cooldowns[i] = (cooldowns[i] - dt).coerceAtLeast(0f)
        shieldTime -= dt
        if (shieldTime <= 0f) shield = 0
    }

    fun canCast(skill: Skill): Boolean =
        skill.kind != SkillType.PASSIVE && knows(skill) && mana >= skill.mana && cooldowns[skill.ordinal] == 0f

    fun cast(skill: Skill) {
        check(canCast(skill))
        mana -= skill.mana
        cooldowns[skill.ordinal] = skill.cooldown
        if (skill == Skill.SHIELD) {
            shield = skill.power
            shieldTime = SHIELD_SECONDS
        }
        if (skill == Skill.SURGE) mana = (mana + skill.power).coerceAtMost(MAX_MANA)
    }

    fun absorb(damage: Int): Int {
        val amount = minOf(shield, damage)
        shield -= amount
        return amount
    }

    fun resetOnRespawn() {
        mana = MAX_MANA
        shield = 0
        shieldTime = 0f
    }

    /** Returns true once, when an event completes the last objective. */
    fun progress(type: QuestType, target: QuestTarget): Boolean {
        val objective = FirstQuest.objectives.getOrNull(questStep) ?: return false
        if (objective.type != type || objective.target != target) return false
        questCount++
        if (questCount < objective.count) return false
        questCount = 0
        questStep++
        return questStep == FirstQuest.objectives.size
    }

    fun snapshot(level: Int) =
        AdventureSnapshot(mana, learned, points(level), shield, questStep, questCount, cooldowns.toList())
}

enum class CombatKind { HIT, HURT, CRITICAL, HEAL, ABSORBED, FIRE, ICE, METEOR, SHIELD, MANA }

data class CombatEvent(
    val id: Long, val kind: CombatKind, val amount: Int,
    val x: Float, val y: Float, val z: Float,
    val fromX: Float = x, val fromY: Float = y, val fromZ: Float = z,
)
