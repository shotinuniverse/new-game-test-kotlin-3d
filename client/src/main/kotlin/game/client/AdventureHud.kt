package game.client

import game.shared.AdventureSnapshot
import game.shared.AdventureState
import game.shared.FirstQuest
import game.shared.Skill
import game.shared.SkillType
import kotlin.math.ceil

internal object AdventureHud {
    fun objectiveText(state: AdventureSnapshot): String {
        val objective = FirstQuest.objectives.getOrNull(state.questStep) ?: return "Задание выполнено"
        return if (objective.count > 1) "${objective.text}   ${state.questCount}/${objective.count}"
        else objective.text
    }

    fun tracker(state: AdventureSnapshot, w: Float) {
        val x = w - 258f
        Ui.rect(x, 79f, 246f, 77f, 0.035f, 0.055f, 0.09f, 0.88f)
        Ui.rect(x, 79f, 3f, 77f, 0.92f, 0.71f, 0.32f, 1f)
        Ui.text("J   ${FirstQuest.title}", x + 13f, 86f, 16f, 1f, 0.83f, 0.42f)
        Ui.text(objectiveText(state), x + 13f, 108f, 14f, 0.93f, 0.95f, 1f)
        Ui.text("K   Навыки     Очки: ${state.points}", x + 13f, 131f, 15f, 0.65f, 0.84f, 1f)
    }

    fun mana(state: AdventureSnapshot, h: Float) {
        val y = h - 40f
        Ui.rect(18f, y, 254f, 16f, 0.04f, 0.08f, 0.17f, 0.94f)
        Ui.rect(20f, y + 2f, 250f * (state.mana / AdventureState.MAX_MANA).coerceIn(0f, 1f), 12f,
            0.15f, 0.47f, 0.95f, 1f)
        Ui.text("Мана ${state.mana.toInt()}/100", 28f, y + 1f, 13f, 1f, 1f, 1f)
        if (state.shield > 0) Ui.text("Щит ${state.shield}", 185f, y + 1f, 13f, 0.8f, 0.9f, 1f)
    }

    fun hotbar(state: AdventureSnapshot, w: Float, h: Float) {
        val step = minOf(64f, (w - 20f) / Skill.entries.size)
        val y = h - 69f
        Skill.entries.forEachIndexed { index, skill ->
            val x = w / 2f - step * Skill.entries.size / 2f + index * step
            val learned = state.learned and skill.bit != 0
            val cd = state.cooldowns.getOrElse(index) { 0f }
            Ui.rect(x, y, step - 3f, 43f, 0.06f, if (learned) 0.16f else 0.09f, 0.22f, 0.94f)
            Ui.frame(x, y, step - 3f, 43f, if (skill.kind == SkillType.ULTIMATE) 0.9f else 0.45f,
                0.55f, 0.73f, 0.85f, 1f)
            if (cd > 0f) Ui.rect(x + 1f, y + 42f - 41f * cd / skill.cooldown,
                step - 5f, 41f * cd / skill.cooldown, 0.01f, 0.02f, 0.04f, 0.70f)
            Ui.text((index + 1).toString(), x + 4f, y + 3f, 13f, 0.8f, 0.9f, 1f)
            Ui.text(skill.shortName, x + 4f, y + 23f, 12f,
                if (learned) 1f else 0.56f, if (learned) 1f else 0.61f, 0.85f)
            if (cd > 0f) Ui.text(ceil(cd).toInt().toString(), x + step - 24f, y + 3f, 13f, 1f, 0.78f, 0.35f)
        }
    }

    fun skills(state: AdventureSnapshot, level: Int, w: Float, h: Float, button: (Float, Float, Float, Float, Skill) -> Unit) {
        val width = minOf(550f, w - 30f)
        val x = (w - width) / 2f
        val row = ((h - 120f) / 8).coerceIn(25f, 38f)
        val height = 74f + row * 8
        val y = (h - height) / 2f
        panel(x, y, width, height, "Навыки")
        Ui.text("Очки: ${state.points}    Нажми на навык, чтобы изучить", x + 18f, y + 43f, 15f, 0.75f, 0.85f, 1f)
        Skill.entries.forEachIndexed { index, skill ->
            val top = y + 66f + index * row
            val known = state.learned and skill.bit != 0
            val canBuy = !known && level >= skill.minimumLevel && state.points > 0
            val kind = when (skill.kind) {
                SkillType.ACTIVE -> "${skill.mana} маны / ${skill.cooldown.toInt()} с"
                SkillType.PASSIVE -> "Пассивный"
                SkillType.ULTIMATE -> "Ульта / ${skill.mana} маны / ${skill.cooldown.toInt()} с"
            }
            Ui.rect(x + 12f, top, width - 24f, row - 3f, 0.12f, if (canBuy) 0.26f else 0.17f, 0.30f, 0.95f)
            Ui.text("${index + 1}. ${skill.title}", x + 20f, top + 5f, 14f, 0.93f, 0.96f, 1f)
            Ui.text(kind, x + width * 0.44f, top + 5f, 13f, 0.72f, 0.85f, 1f)
            val status = when {
                known -> "Изучен"
                canBuy -> "Изучить"
                else -> "Уровень ${skill.minimumLevel}"
            }
            Ui.text(status, x + width - 105f, top + 5f, 13f, 0.9f, if (canBuy) 0.94f else 0.76f, 0.55f)
            if (canBuy) button(x + 12f, top, x + width - 12f, top + row - 3f, skill)
        }
    }

    fun quest(state: AdventureSnapshot, w: Float, h: Float, bellStage: Int = 0) {
        val width = minOf(460f, w - 28f)
        val x = (w - width) / 2f
        val y = h / 2f - 144f
        panel(x, y, width, 288f, "Задания")
        Ui.text(game.shared.BellQuest.TITLE,x+18f,y+210f,20f,1f,0.83f,0.42f)
        Ui.text(game.shared.BellQuest.objective(bellStage),x+18f,y+244f,15f,0.91f,0.88f,0.82f)
        Ui.text(FirstQuest.title, x + 18f, y + 47f, 20f, 1f, 0.83f, 0.42f)
        FirstQuest.objectives.forEachIndexed { index, objective ->
            val count = when {
                state.questStep > index -> objective.count
                state.questStep == index -> state.questCount
                else -> 0
            }
            Ui.text("${objective.text}    $count/${objective.count}", x + 18f, y + 80f + index * 26f, 16f,
                0.85f, if (state.questStep > index) 1f else 0.87f, 0.92f)
        }
        val reward = if (state.questStep >= FirstQuest.objectives.size) "Награда получена"
        else "Награда: ${FirstQuest.GOLD} золота и ${FirstQuest.XP} опыта"
        Ui.text(reward, x + 18f, y + 173f, 16f, 0.97f, 0.80f, 0.43f)
    }

    private fun panel(x: Float, y: Float, w: Float, h: Float, title: String) {
        Ui.rect(x, y, w, h, 0.045f, 0.07f, 0.115f, 0.98f)
        Ui.frame(x, y, w, h, 0.44f, 0.64f, 0.86f, 0.9f)
        Ui.text(title, x + 18f, y + 10f, 25f, 0.95f, 0.97f, 1f)
    }
}
