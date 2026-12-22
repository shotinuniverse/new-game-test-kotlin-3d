package game.shared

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

data class AdventureSnapshot(val questStep: Int = 0, val questCount: Int = 0)

class AdventureState(var questStep: Int = 0, var questCount: Int = 0) {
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

    fun snapshot() = AdventureSnapshot(questStep, questCount)
}

enum class CombatKind { HIT, HURT, CRITICAL, HEAL, ABSORBED, SHOT, MISFIRE, PARRY, COUNTER, SHOT_HIT, MISS, BACKSTAB }

data class CombatEvent(
    val id: Long, val kind: CombatKind, val amount: Int,
    val x: Float, val y: Float, val z: Float,
    val fromX: Float = x, val fromY: Float = y, val fromZ: Float = z,
    val defenderId: Long? = null, val attackerId: Long? = null,
)
