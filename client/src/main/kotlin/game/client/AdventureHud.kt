package game.client

import game.shared.AdventureSnapshot
import game.shared.FirstQuest

internal object AdventureHud {
    fun objectiveText(state: AdventureSnapshot): String {
        val objective = FirstQuest.objectives.getOrNull(state.questStep) ?: return "Задание выполнено"
        return if (objective.count > 1) "${objective.text}   ${state.questCount}/${objective.count}"
        else objective.text
    }

    fun tracker(state: AdventureSnapshot, w: Float, points: Int?) {
        val x = w - 258f
        Ui.rect(x, 102f, 246f, 77f, 0.035f, 0.055f, 0.09f, 0.88f)
        Ui.rect(x, 102f, 3f, 77f, 0.92f, 0.71f, 0.32f, 1f)
        Ui.text("J   ${FirstQuest.title}", x + 13f, 109f, 16f, 1f, 0.83f, 0.42f)
        Ui.text(objectiveText(state), x + 13f, 131f, 14f, 0.93f, 0.95f, 1f)
        val label = points?.let { "K   Атрибуты     Очки: $it" } ?: "K   Атрибуты"
        Ui.text(label, x + 13f, 154f, 15f, 0.65f, 0.84f, 1f)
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
