package game.client

import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill
import org.lwjgl.opengl.GL11.*

internal object CharacterPanel {
    private const val LEFT = 270f
    private const val RIGHT = 456f
    private const val HEIGHT = 540f
    private const val GOLD = 0xE2BD80
    private const val PAPER = 0xF0E3CE
    private const val MUTED = 0xB8A892

    fun draw(
        progress: CharacterProgress, level: Int, width: Float, height: Float, cursorX: Float, cursorY: Float,
        onButton: (Float, Float, Float, Float, Attribute, Int) -> Unit,
    ) {
        if (width <= 24f || height <= 24f) return
        val scale = minOf(1f, (width - 24f) / (LEFT + RIGHT), (height - 24f) / HEIGHT)
        val x = (width - (LEFT + RIGHT) * scale) / 2f
        val y = (height - HEIGHT * scale) / 2f
        val mx = (cursorX - x) / scale
        val my = (cursorY - y) / scale
        val points = progress.attributePoints(level)
        val hovered = Attribute.entries.firstOrNull {
            mx in 12f..LEFT && my in top(it)..top(it) + 48f
        }

        Ui.rect(0f, 0f, width, height, 0.06f, 0.04f, 0.03f, 0.52f)
        glPushMatrix()
        glTranslatef(x, y, 0f)
        glScalef(scale, scale, 1f)
        panel(0f, LEFT, HEIGHT)
        text("Характеристики", 20f, 14f, 25f, GOLD)
        text("Уровень $level   •   Свободные очки: $points", 20f, 57f, 16f, PAPER)

        for (attribute in Attribute.entries) {
            val row = top(attribute)
            val value = progress.attribute(attribute)
            val available = points > 0 && value < CharacterProgress.MAX_ATTRIBUTE
            val buttonX = LEFT - 51f
            val buttonY = row + 8f
            fill(12f, row, LEFT - 24f, 48f, if (attribute == hovered) 0x4E3C2B else 0x30261F)
            fill(12f, row + 47f, LEFT - 24f, 1f, if (attribute == hovered) GOLD else 0x695039)
            text(attribute.title, 20f, row + 12f, 18f, PAPER)
            text(value.toString(), LEFT - 82f, row + 12f, 18f, GOLD)
            fill(buttonX, buttonY, 32f, 32f, when {
                !available -> 0x302820
                mx in buttonX..buttonX + 32f && my in buttonY..buttonY + 32f -> 0x8B673E
                else -> 0x57402B
            })
            text("+", buttonX + 9f, buttonY, 24f, if (available) GOLD else MUTED)
            if (available) onButton(x + buttonX * scale, y + buttonY * scale,
                x + (buttonX + 32f) * scale, y + (buttonY + 32f) * scale, attribute, value + 1)
        }
        val conscience = if (progress.conscience > 0) "+${progress.conscience}" else progress.conscience.toString()
        text("Совесть   $conscience", 20f, 432f, 17f, PAPER)
        text("Наведи на атрибут для просмотра", 20f, 475f, 14f, MUTED)
        text("K / Esc   Закрыть", 20f, 505f, 14f, GOLD)

        if (hovered != null) details(progress, hovered)
        glPopMatrix()
    }

    private fun details(progress: CharacterProgress, attribute: Attribute) {
        val left = LEFT + 16f
        val width = RIGHT - 32f
        val skills = Skill.entries.filter { it.relatedTo(attribute) }
        panel(LEFT, RIGHT, if (skills.isEmpty()) 148f else 102f + skills.size * 85f)
        text(attribute.title, left, 16f, 23f, GOLD)
        wrap(attribute.description, width, 15f).forEachIndexed { i, line ->
            text(line, left, 47f + i * 18f, 15f, PAPER)
        }
        if (skills.isEmpty()) {
            text("Связанных навыков нет", left, 101f, 16f, MUTED)
            return
        }
        for ((index, skill) in skills.withIndex()) {
            val y = 92f + index * 85f
            val stage = progress.skillStage(skill)
            fill(left, y, width, 1f, 0x6A5038)
            text(skill.title, left, y + 5f, 16f, PAPER)
            val buffered = progress.bufferedExperience(skill)
            val current = buildString {
                append("Ур. ${progress.skillLevel(skill)} / ${progress.skillCap(skill)}")
                if (buffered > 0) append("  •  Запас $buffered")
            }
            text(current, left + width - Ui.textWidth(current, 16f), y + 5f, 16f, GOLD)
            val description = "${stage.title} • ${skill.description(stage)}"
            wrap(description, width, 14f).forEachIndexed { i, line ->
                text(line, left, y + 28f + i * 17f, 14f, PAPER)
            }
            val next = progress.nextRequirement(skill)
            val requirement = if (next == null) "Открыт предел 100" else {
                val secondary = skill.secondary?.let { " + ${it.title} ${next.secondary}" }.orEmpty()
                "${next.title} (${next.cap})   ${skill.primary.title} ${next.primary}$secondary"
            }
            text(requirement, left, y + 63f, 13f, MUTED)
        }
    }

    private fun top(attribute: Attribute) = 84f + attribute.ordinal * 55f

    private fun panel(x: Float, width: Float, height: Float) {
        fill(x, 0f, width, height, 0x241C17)
        Ui.frame(x, 0f, width, height, 0.59f, 0.43f, 0.27f, 1f)
    }

    private fun wrap(value: String, width: Float, px: Float): List<String> = buildList {
        var line = ""
        for (word in value.split(' ')) {
            val joined = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && Ui.textWidth(joined, px) > width) {
                add(line)
                line = word
            } else line = joined
        }
        if (line.isNotEmpty()) add(line)
    }

    private fun text(value: String, x: Float, y: Float, px: Float, color: Int) =
        Ui.text(value, x, y, px, red(color), green(color), blue(color))

    private fun fill(x: Float, y: Float, w: Float, h: Float, color: Int) =
        Ui.rect(x, y, w, h, red(color), green(color), blue(color), 1f)

    private fun red(color: Int) = (color shr 16 and 255) / 255f
    private fun green(color: Int) = (color shr 8 and 255) / 255f
    private fun blue(color: Int) = (color and 255) / 255f
}
