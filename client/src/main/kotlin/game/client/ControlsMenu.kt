package game.client

internal class ControlsMenu(val bindings: Controls) {
    var open = false
        private set
    private var pending: Int? = null
    private var error: String? = null

    fun show() { open = true }

    fun back() {
        if (pending == null) open = false
        pending = null
        error = null
    }

    fun capture(key: Int): Boolean {
        val id = pending ?: return false
        error = bindings.assign(id, key)
        if (error == null) pending = null
        return true
    }

    // Draw and hit-test in the same logical coordinates.
    fun layout(w: Float, h: Float, mx: Float, my: Float, click: Boolean) {
        val s = minOf(w / 900f, h / 680f, 1.45f)
        if (s <= 0f) return
        val x = (w - 860f * s) / 2f
        val y = (h - 650f * s) / 2f
        fun text(value: String, left: Float, top: Float, size: Float, gold: Boolean = false) {
            if (!click) Ui.text(value, x + left*s, y + top*s, size*s, 1f,
                if (gold) 0.79f else 0.93f, if (gold) 0.46f else 0.82f)
        }
        fun row(left: Float, top: Float, width: Float, selected: Boolean = false): Boolean {
            val height = if (top < 560f) 28f else 32f
            val hot = (mx-x)/s in left..left+width && (my-y)/s in top..top+height
            if (!click) {
                Ui.rect(x+left*s, y+top*s, width*s, height*s, if (hot || selected) 0.35f else 0.13f, 0.09f, 0.07f, 0.98f)
                if (selected || hot) Ui.frame(x+left*s, y+top*s, width*s, height*s, 0.88f, 0.64f, 0.31f, 1f)
            }
            return click && hot
        }
        if (!click) {
            Ui.rect(0f, 0f, w, h, 0.02f, 0.015f, 0.015f, 0.64f)
            Ui.rect(x, y, 860*s, 650*s, 0.065f, 0.046f, 0.035f, 0.98f)
            Ui.frame(x, y, 860*s, 650*s, 0.76f, 0.55f, 0.3f, 1f)
        }
        text("Управление", 24f, 14f, 30f, true)
        val instruction = when (pending) {
            null -> "Выберите действие для переназначения"
            ATTACK, BLOCK -> "Нажмите клавишу или кнопку мыши"
            else -> "Нажмите новую клавишу"
        }
        val cancel = if (pending == null) "" else "   ·   Esc — отмена"
        text((error ?: instruction) + cancel, 24f, 56f, 16f, true)
        bindings.actions.entries.forEachIndexed { index, (id, name) ->
            val left = 24f + (index / 16) * 414f
            val top = 83f + (index % 16) * 29f
            if (row(left, top, 398f, pending == id)) {
                pending = id
                error = null
            }
            text(name, left+12f, top+6f, 17f)
            text(if (pending == id) "..." else bindings.label(id), left+266f, top+6f, 16f, true)
        }
        text("Esc — пауза и возврат     ·     Мышь — обзор     ·     Колесо — масштаб и прокрутка", 24f, 560f, 16f)
        text("ЛКМ — выбор, поворот героя и сдвиг карты     ·     ПКМ — действия с предметом", 24f, 585f, 16f)
        if (row(24f, 608f, 230f)) error = bindings.reset()
        text("Сбросить назначения", 40f, 614f, 17f, true)
        if (row(688f, 608f, 148f)) back()
        text("Назад", 731f, 614f, 17f)
    }
}
