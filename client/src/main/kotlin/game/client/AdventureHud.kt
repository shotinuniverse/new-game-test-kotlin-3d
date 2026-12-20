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

    fun quest(state: AdventureSnapshot, w: Float, h: Float, bellStage: Int = 0,
              control: (Float, Float, Float, Float, () -> Unit) -> Unit = { _, _, _, _, _ -> },
              navigate: (String) -> Unit = {}) {
        if (w <= 24f || h <= 24f) return
        val scale = minOf((w - 24f) / 1120f, (h - 24f) / 630f, 1.35f)
        val ox = (w - 1120f * scale) / 2f
        val oy = (h - 630f * scale) / 2f
        Ui.rect(0f, 0f, w, h, 0.06f, 0.04f, 0.03f, 0.68f)
        org.lwjgl.opengl.GL11.glPushMatrix()
        org.lwjgl.opengl.GL11.glTranslatef(ox, oy, 0f)
        org.lwjgl.opengl.GL11.glScalef(scale, scale, 1f)
        NotebookArt.draw("notebook-blank", 0f, 0f, 1120f, 630f)
        val tabs = listOf("Атрибуты", "Навыки", "Журнал", "Инвентарь")
        val sizes = listOf(132f, 105f, 106f, 130f)
        var x = 42f
        tabs.forEachIndexed { i, label ->
            val left = x
            ink(label, left, 24f, 21f, i == 2)
            control(ox + left * scale, oy + 20f * scale, ox + (left + sizes[i]) * scale, oy + 55f * scale) {
                when (i) {
                    0 -> navigate("attributes")
                    1 -> navigate("skills")
                    3 -> navigate("inventory")
                }
            }
            if (i == 2) Ui.rect(left, 53f, sizes[i] - 12f, 2f, 0.47f, 0.12f, 0.08f, 1f)
            x += sizes[i]
        }
        ink("Журнал", 42f, 83f, 30f, true)
        ink(FirstQuest.title, 44f, 138f, 22f, true)
        FirstQuest.objectives.forEachIndexed { index, objective ->
            val count = when {
                state.questStep > index -> objective.count
                state.questStep == index -> state.questCount
                else -> 0
            }
            ink("${objective.text}    $count/${objective.count}", 44f, 182f + index * 33f, 18f)
        }
        ink(if (state.questStep >= FirstQuest.objectives.size) "Награда получена"
            else "Награда: ${FirstQuest.GOLD} золота и ${FirstQuest.XP} опыта", 44f, 321f, 18f)
        ink(game.shared.BellQuest.TITLE, 600f, 110f, 27f, true)
        ink(game.shared.BellQuest.objective(bellStage), 600f, 166f, 20f)
        ink("J / Esc — закрыть", 856f, 586f, 16f)
        org.lwjgl.opengl.GL11.glPopMatrix()
    }

    private fun ink(value: String, x: Float, y: Float, px: Float, red: Boolean = false) {
        Ui.text(value, x, y, px, if (red) 0.47f else 0.22f, if (red) 0.12f else 0.14f, 0.08f)
    }
    private fun panel(x: Float, y: Float, w: Float, h: Float, title: String) {
        Ui.rect(x, y, w, h, 0.045f, 0.07f, 0.115f, 0.98f)
        Ui.frame(x, y, w, h, 0.44f, 0.64f, 0.86f, 0.9f)
        Ui.text(title, x + 18f, y + 10f, 25f, 0.95f, 0.97f, 1f)
    }
}
