package game.client

import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill
import game.shared.SkillStage
import game.shared.WoundRules
import game.shared.Wounds
import java.awt.image.BufferedImage
import org.lwjgl.opengl.GL11.*

internal object CharacterPanel {
    private const val W = 1120f
    private const val H = 630f
    private const val INK = 0x392316
    private const val RED = 0x792016
    private val order = listOf(Attribute.STRENGTH, Attribute.DEXTERITY, Attribute.INTELLECT,
        Attribute.ENLIGHTENMENT, Attribute.CHARISMA, Attribute.ARCANE_KNOWLEDGE)
    private val pictures = listOf("transparent-strength", "transparent-dexterity", "transparent-intelligence",
        "transparent-enlightenment", "transparent-charisma", "transparent-arcane")
    private val descriptions = listOf(
        "Укрепляет тело, помогает владеть оружием и переносить нагрузки.",
        "Делает выстрел точнее, шаг тише, а движения проворнее.",
        "Помогает постигать устройство механизмов и законы природы.",
        "Открывает взору то, что сокрыто от обыкновенного человека.",
        "Придаёт словам вес, помогает убеждать людей и заключать сделки.",
        "Позволяют постигать зельеварение и неоалхимическую защиту.",
    )
    private var selected = Attribute.STRENGTH
    private var skillIndex = 0
    private var skillPage = 0
    private var skillsOpen = false
    fun showSkills(show: Boolean) { skillsOpen = show }

    fun draw(
        progress: CharacterProgress, level: Int, width: Float, height: Float, cursorX: Float, cursorY: Float,
        wounds: Wounds = Wounds.NONE,
        image: (String) -> BufferedImage? = { null },
        onControl: (Float, Float, Float, Float, () -> Unit) -> Unit = { _, _, _, _, _ -> },
        onNavigate: (String) -> Unit = {},
        onPageTurn: () -> Unit = {},
        onButton: (Float, Float, Float, Float, Attribute, Int) -> Unit,
    ) {
        if (width <= 24f || height <= 24f) return
        val scale = minOf((width - 24f) / W, (height - 24f) / H, 1.35f)
        val ox = (width - W * scale) / 2f
        val oy = (height - H * scale) / 2f
        val mx = (cursorX - ox) / scale
        val my = (cursorY - oy) / scale
        fun control(x: Float, y: Float, w: Float, h: Float, action: () -> Unit) {
            onControl(ox + x * scale, oy + y * scale, ox + (x + w) * scale, oy + (y + h) * scale, action)
        }
        Ui.rect(0f, 0f, width, height, 0.06f, 0.04f, 0.03f, 0.68f)
        glPushMatrix()
        glTranslatef(ox, oy, 0f)
        glScalef(scale, scale, 1f)
        NotebookArt.draw("notebook-blank", 0f, 0f, W, H)
        val tabs = listOf("Атрибуты", "Навыки", "Журнал", "Инвентарь")
        val widths = listOf(132f, 105f, 106f, 130f)
        var tx = 42f
        tabs.forEachIndexed { i, label ->
            val x = tx
            text(label, x, 24f, 21f, if ((i == 0 && !skillsOpen) || (i == 1 && skillsOpen)) RED else INK)
            control(x, 20f, widths[i], 34f) {
                when (i) {
                    0 -> if (skillsOpen) { skillsOpen = false; onPageTurn() }
                    1 -> if (!skillsOpen) { skillsOpen = true; onPageTurn() }
                    2 -> onNavigate("journal")
                    3 -> onNavigate("inventory")
                }
            }
            if ((i == 0 && !skillsOpen) || (i == 1 && skillsOpen)) {
                inkLine(x, 53f, widths[i] - 12f, i, RED, 0.85f, 1.5f)
            }
            tx += widths[i]
        }
        if (skillsOpen) {
            drawSkills(progress, mx, my, ::control, image, onPageTurn)
        } else {
            val points = progress.attributePoints(level)
            text("Уровень героя  $level", 43f, 72f, 21f, INK)
            text("Свободных очков  $points", 280f, 72f, 20f, INK)
            var hoveredButton: Attribute? = null
            order.forEachIndexed { index, attribute ->
                val y = 111f + index * 76f
                val value = progress.attribute(attribute)
                val hot = mx in 40f..529f && my in y..y + 69f
                if (hot) selected = attribute
                if (selected == attribute) {
                    inkLine(139f, y + 46f, Ui.textWidth(attribute.title, 24f), index + 8, RED, 0.85f, 1.6f)
                }
                val iconEdges = floatArrayOf(0f, 0.20f, 0.36f, 0.51f, 0.68f, 0.83f, 1f)
                NotebookArt.drawRegionContained("transparent-attribute-icons", 47f, y + 6f, 79f, 55f,
                    0.29f, iconEdges[index], 0.71f, iconEdges[index + 1])
                text(attribute.title, 138f, y + 14f, 24f, INK)
                text(value.toString(), 434f, y + 14f, 24f, INK)
                val canRaise = points > 0 && value < CharacterProgress.MAX_ATTRIBUTE
                val buttonHot = mx in 479f..520f && my in y + 9f..y + 55f
                if (buttonHot) hoveredButton = attribute
                inkButton(499.5f, y + 30.5f, index, if (canRaise) 0.9f else 0.30f, buttonHot && canRaise)
                if (canRaise) onButton(ox + 479f * scale, oy + (y + 10f) * scale,
                    ox + 520f * scale, oy + (y + 51f) * scale, attribute, value + 1)
            }
            val idx = order.indexOf(selected).coerceAtLeast(0)
            text(selected.title, 604f, 30f, 30f, RED)
            NotebookArt.drawContained(pictures[idx], 597f, 82f, 456f, 405f)
            wrap(descriptions[idx], 454f, 23f).forEachIndexed { i, line -> text(line, 603f, 501f + i * 29f, 23f, 0x1C100B) }
            WoundRules.notebookLines(wounds).forEachIndexed { i, line ->
                text(line, 44f, 528f + i * 16f, 15f, if (wounds.afflicted) RED else INK)
            }
            text("Совесть  ${progress.conscience}", 44f, 600f, 17f, INK)
            if (hoveredButton != null) tooltip(progress, level, hoveredButton!!)
        }
        glPopMatrix()
    }

    private fun drawSkills(p: CharacterProgress, mx: Float, my: Float,
                           control: (Float, Float, Float, Float, () -> Unit) -> Unit,
                           image: (String) -> BufferedImage?,
                           onPageTurn: () -> Unit) {
        val all = Skill.entries
        val size = 8
        val start = skillPage * size
        text("Навыки героя", 44f, 73f, 23f, INK)
        all.drop(start).take(size).forEachIndexed { row, skill ->
            val y = 112f + row * 52f
            skillPicture(skill, image, 48f, y + 2f, 49f, 39f)
            if (mx in 42f..530f && my in y..y + 48f) skillIndex = start + row
            if (all[skillIndex] == skill) {
                inkLine(103f, y + 34f, Ui.textWidth(skill.title, 17f), row + 14, RED, 0.8f, 1.4f)
            }
            text(skill.title, 103f, y + 8f, 17f, INK)
            val count = "${p.skillLevel(skill)} / ${p.skillCap(skill)}"
            text(count, 506f - Ui.textWidth(count, 18f), y + 9f, 18f, RED)
        }
        text("‹ Назад", 50f, 548f, 20f, if (skillPage > 0) RED else 0xA68F77)
        text("Вперёд ›", 402f, 548f, 20f, if (start + size < all.size) RED else 0xA68F77)
        if (skillPage > 0) control(45f, 543f, 110f, 35f) { skillPage--; onPageTurn() }
        if (start + size < all.size) control(395f, 543f, 125f, 35f) { skillPage++; onPageTurn() }
        val skill = all[skillIndex.coerceIn(all.indices)]
        text(skill.title, 600f, 80f, 26f, RED)
        text("${p.skillStage(skill).title}   ${p.skillLevel(skill)} / ${p.skillCap(skill)}", 600f, 129f, 22f, INK)
        val lines = wrap(skill.description(p), 450f, 22f)
        val detailTop = 424f - (lines.size - 2).coerceAtLeast(0) * 29f
        skillPicture(skill, image, 638f, 164f, 355f, detailTop - 179f)
        lines.forEachIndexed { i, line ->
            text(line, 600f, detailTop + i * 29f, 22f, INK)
        }
        val next = p.nextRequirement(skill)
        val requirement = if (skill == Skill.ONE_HANDED && p.skillLevel(skill) == 100) {
            "Шанс 25% нанести полуторный урон мечом."
        } else if (next == null) "Открыт предел 100" else if (skill == Skill.ONE_HANDED) {
            "Для роста выше ${p.skillCap(skill)} нужна сила ${next.primary}"
        } else {
            val extra = skill.secondary?.let { " и ${it.title} ${next.secondary}" }.orEmpty()
            "Для ступени «${next.title}»: ${skill.primary.title} ${next.primary}$extra"
        }
        val requirementTop = 490f
        wrap(requirement, 450f, 19f).forEachIndexed { i, line -> text(line, 600f, requirementTop + i * 27f, 19f, INK) }
        text("Запас опыта: ${p.bufferedExperience(skill)}", 600f, 550f, 19f, INK)
    }

    private fun skillPicture(skill: Skill, image: (String) -> BufferedImage?, x: Float, y: Float, width: Float, height: Float) {
        val region = SkillArt.region(skill)
        val bitmap = image(region.key)
        if (bitmap != null) {
            val aspect = bitmap.width * (region.u1 - region.u0) / (bitmap.height * (region.v1 - region.v0))
            val drawWidth = minOf(width, height * aspect)
            val drawHeight = drawWidth / aspect
            Ui.imageRegion(region.key, bitmap, x + (width - drawWidth) / 2f, y + (height - drawHeight) / 2f,
                drawWidth, drawHeight, region.u0, region.v0, region.u1, region.v1)
        } else {
            NotebookArt.drawRegionContained(region.key, x, y, width, height, region.u0, region.v0, region.u1, region.v1)
        }
    }

    private fun tooltip(p: CharacterProgress, level: Int, attribute: Attribute) {
        val current = p.attribute(attribute)
        // Preview is available even when no points remain; this temporary value is never saved.
        val previewLevel = level + if (p.attributePoints(level) == 0) 1 else 0
        val raised = p.raise(attribute, previewLevel, current + 1)
        val lines = mutableListOf<String>()
        lines += if (current >= CharacterProgress.MAX_ATTRIBUTE) "Достигнут максимум" else "${attribute.title}: $current → ${current + 1}"
        when {
            current >= CharacterProgress.MAX_ATTRIBUTE -> Unit
            raised == null -> lines += "Повышение недоступно"
            else -> {
                if (p.attributePoints(level) == 0) lines += "Нет свободных очков"
                val affected = Skill.entries.filter { it.relatedTo(attribute) }
                val changes = affected.filter { raised.skillCap(it) > p.skillCap(it) }
                if (changes.isNotEmpty()) {
                    changes.forEach { lines += "${it.title}: ${p.skillCap(it)} → ${raised.skillCap(it)}" }
                } else {
                    lines += "Пределы навыков без изменений"
                    val next = affected.mapNotNull { skill ->
                        p.nextRequirement(skill)?.let { stage ->
                            val requirement = if (skill.primary == attribute) stage.primary else stage.secondary
                            if (requirement > current) stage to requirement else null
                        }
                    }.minByOrNull { it.second }
                    if (next != null) lines += "${next.first.title}: ${attribute.title} ${next.second}"
                }
                if (attribute == Attribute.STRENGTH) lines += "Урон ближнего боя: ${p.meleeDamageBonus()} → ${raised.meleeDamageBonus()}"
            }
        }
        val boxH = 38f + lines.size * 23f
        fill(570f, 125f, 500f, boxH, 0xF7E5BD, 0.97f)
        Ui.frame(570f, 125f, 500f, boxH, 0.39f, 0.24f, 0.14f, 0.9f, 1f)
        lines.forEachIndexed { i, line -> text(line, 583f, 136f + i * 23f, 17f, INK) }
    }

    private fun wrap(value: String, width: Float, px: Float): List<String> = buildList {
        var line = ""
        for (word in value.split(' ')) {
            val joined = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && Ui.textWidth(joined, px) > width) { add(line); line = word } else line = joined
        }
        if (line.isNotEmpty()) add(line)
    }

    private fun text(s: String, x: Float, y: Float, px: Float, c: Int) =
        Ui.text(s, x, y, px, (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)

    /** Fixed variations look like ink strokes and stay still between frames. */
    internal fun inkLine(x: Float, y: Float, length: Float, variant: Int, color: Int, alpha: Float, width: Float) {
        glPushAttrib(GL_LINE_BIT or GL_CURRENT_BIT or GL_ENABLE_BIT)
        glDisable(GL_TEXTURE_2D)
        glEnable(GL_LINE_SMOOTH)
        glLineWidth(width)
        glBegin(GL_LINE_STRIP)
        for (i in 0..32) {
            val t = i / 32f
            val wave = kotlin.math.sin(t * 8.3f + variant * 1.7f) * 0.65f +
                kotlin.math.sin(t * 17.1f + variant * 0.9f) * 0.24f
            val fade = (minOf(t, 1f - t) * 9f).coerceIn(0.18f, 1f)
            glColor4f((color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f,
                (color and 255) / 255f, alpha * fade)
            glVertex2f(x + length * t, y + wave)
        }
        glEnd()
        glPopAttrib()
    }

    private fun inkButton(cx: Float, cy: Float, variant: Int, alpha: Float, hot: Boolean) {
        glPushAttrib(GL_LINE_BIT or GL_CURRENT_BIT or GL_ENABLE_BIT)
        glDisable(GL_TEXTURE_2D)
        glEnable(GL_LINE_SMOOTH)
        glLineWidth(if (hot) 2.2f else 1.5f)
        glColor4f(0.46f, 0.13f, 0.08f, alpha)
        glBegin(GL_LINE_STRIP)
        for (i in 0..40) {
            val angle = i * 2f * kotlin.math.PI.toFloat() / 40f
            val wobble = kotlin.math.sin(angle * 3f + variant * 0.7f) * 0.8f
            glVertex2f(cx + kotlin.math.cos(angle) * (18f + wobble),
                cy + kotlin.math.sin(angle) * (17f + wobble * 0.6f))
        }
        glEnd()
        glPopAttrib()
        inkLine(cx - 8f, cy, 16f, variant + 31, RED, alpha, 1.6f)
        glPushMatrix()
        glTranslatef(cx, cy, 0f)
        glRotatef(90f, 0f, 0f, 1f)
        inkLine(-8f, 0f, 16f, variant + 37, RED, alpha, 1.6f)
        glPopMatrix()
    }

    private fun fill(x: Float, y: Float, w: Float, h: Float, c: Int, a: Float) =
        Ui.rect(x, y, w, h, (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, a)
}
