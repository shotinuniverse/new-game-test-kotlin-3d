package game.shared

object Laboratory {
    const val GUARDIAN = 1004L
    const val UNSTARTED = 0
    const val BRIEFED = 1
    const val SAMPLED = 2
    const val CONNECTED = 3
    const val SOLD = 4
    const val CABINET_UNLOCKED = 5

    enum class Station(override val id: Long, override val x: Float, override val z: Float) : QuestInteraction {
        KEEPER(2100,11.2f,42.2f),
        SAMPLE(2101,11.2f,46.5f),
        RETORT(2102,6.8f,46.5f),
        BUYER(2103,6.8f,42.2f);

        override fun advance(stage: Int, guardianDefeated: Boolean): QuestChange? =
            when (val next = next(stage, this, guardianDefeated)) {
                stage -> null
                SOLD -> QuestChange(next, gold = 45)
                CONNECTED -> QuestChange(next, xp = 35)
                else -> QuestChange(next)
            }

        fun practice(progress: CharacterProgress, stage: Int): CharacterProgress = when (stage) {
            SAMPLED -> progress.practice(Skill.GATHERING,
                CharacterProgress.TASK_XP + progress.attribute(Attribute.INTELLECT) - 1)
            CONNECTED -> progress.practice(Skill.BREWING,
                CharacterProgress.TASK_XP + progress.attribute(Attribute.ARCANE_KNOWLEDGE) - 1)
            SOLD -> progress.practice(Skill.TRADE, CharacterProgress.TASK_XP)
            else -> progress
        }

        fun payout(change: QuestChange, progress: CharacterProgress): Int {
            if (change.stage != SOLD) return change.gold
            return change.gold + progress.attribute(Attribute.CHARISMA) - 1 + progress.skillLevel(Skill.TRADE) / 10
        }

        fun observation(progress: CharacterProgress, stage: Int): String? = when {
            this == KEEPER && stage == CONNECTED && progress.attribute(Attribute.ENLIGHTENMENT) >= 10 ->
                "В остывшей реторте отражается рука. У стола никого нет."
            this == SAMPLE && stage == SAMPLED && progress.skillStage(Skill.GATHERING) >= SkillStage.ADEPT &&
                progress.attribute(Attribute.ARCANE_KNOWLEDGE) >= 3 ->
                "На восковой пробке выступил редкий осадок. Влага лишит его свойств."
            else -> null
        }

        override fun near(px: Float, py: Float, pz: Float) =
            WorldCollision.Building.LAB.inside(px, pz) &&
                WorldRules.distanceSquared(x - px, Terrain.height(x, z) - py, z - pz) <= 2.1f * 2.1f
    }

    fun next(stage: Int, station: Station, guardianDefeated: Boolean) = when {
        stage == UNSTARTED && station == Station.KEEPER -> BRIEFED
        stage == UNSTARTED && station == Station.SAMPLE && guardianDefeated -> SAMPLED
        station == Station.SAMPLE && (stage == CABINET_UNLOCKED || (stage == BRIEFED && guardianDefeated)) -> SAMPLED
        stage == SAMPLED && station == Station.RETORT -> CONNECTED
        stage == SAMPLED && station == Station.BUYER -> SOLD
        else -> stage
    }

    fun journal(stage: Int, cityWorld: Boolean = false) = when (stage) {
        BRIEFED -> {
            if (cityWorld) "Одолей сторожа с оранжевым кольцом во дворе казённой лаборатории."
            else "Одолей сторожа с оранжевым кольцом в лагере у реки, западнее озера."
        }
        CABINET_UNLOCKED -> "Сторож повержен. Подойди к шкафу у дальней стены слева и нажми E."
        SAMPLED -> "Нагрей образец в реторте или продай оба скупщику."
        CONNECTED -> "Лаборант: второй образец нагрелся сам. Связь доказана."
        SOLD -> "Лаборант: образцы разошлись по рукам. Опыт закрыт."
        else -> {
            if (cityWorld) "Казённая лаборатория находится на востоке города. Поговори с лаборантом."
            else "Лаборатория на восточной стороне городской площади. Поговори с лаборантом."
        }
    }
}
