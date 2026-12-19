package game.client

internal class OverlayMenu(
    private val mainMenu: Boolean,
    private val onContinue: () -> Unit,
    private val onReturnToMenu: () -> Unit,
    private val onExit: () -> Unit,
    private val graphics: GraphicsOptions,
    private val onChangeResolution: () -> Unit,
    private val onToggleFullscreen: () -> Unit,
) {
    private var settingsOpen = false

    private data class Button(val label: String, val action: () -> Unit)

    private val buttons: List<Button>
        get() = if (settingsOpen) {
            val mode = if (graphics.fullscreen) "ВКЛ" else "ВЫКЛ"
            val resolution = graphics.resolution?.toString() ?: "Авто"
            val sensitivity = (graphics.sensitivity * 100).toInt()
            listOf(
                Button("Полноэкранный режим: $mode", onToggleFullscreen),
                Button("Разрешение: $resolution", onChangeResolution),
                Button("Чувствительность: $sensitivity%", graphics::nextSensitivity),
                Button("Назад") { settingsOpen = false },
            )
        } else {
            buildList {
                add(Button(if (mainMenu) "Играть" else "Продолжить", onContinue))
                add(Button("Настройки") { settingsOpen = true })
                if (!mainMenu) add(Button("Выйти в меню", onReturnToMenu))
                add(Button("Выход", onExit))
            }
        }

    fun escape() {
        when {
            settingsOpen -> settingsOpen = false
            mainMenu -> onExit()
            else -> onContinue()
        }
    }

    fun draw(w: Float, h: Float, mouseX: Float, mouseY: Float) {
        Ui.rect(0f, 0f, w, h, 0f, 0f, 0f, 0.65f)
        val title = when {
            settingsOpen -> "Настройки"
            mainMenu -> "Главное меню"
            else -> "Пауза"
        }
        val rows = buttons
        val x = (w - WIDTH) / 2f
        val y = top(h, rows.size)
        val height = panelHeight(rows.size)
        Ui.rect(x, y, WIDTH, height, 0.05f, 0.07f, 0.1f, 0.95f)
        Ui.frame(x, y, WIDTH, height, 0.5f, 0.6f, 0.8f, 0.9f)
        Ui.text(title, x + 20f, y + 16f, 28f, 1f, 1f, 1f)
        rows.forEachIndexed { index, button ->
            val rowY = y + HEADER + index * (ROW_HEIGHT + GAP)
            val hovered = hit(w, rowY, mouseX, mouseY)
            Ui.rect(x + INSET, rowY, WIDTH - 2 * INSET, ROW_HEIGHT,
                if (hovered) 0.2f else 0.12f, if (hovered) 0.3f else 0.16f,
                if (hovered) 0.45f else 0.23f, 0.95f)
            Ui.text(button.label, (w - Ui.textWidth(button.label, 18f)) / 2f,
                rowY + 12f, 18f, 1f, 1f, 1f)
        }
    }

    fun click(w: Float, h: Float, mouseX: Float, mouseY: Float) {
        val rows = buttons
        val firstY = top(h, rows.size) + HEADER
        rows.forEachIndexed { index, button ->
            if (hit(w, firstY + index * (ROW_HEIGHT + GAP), mouseX, mouseY)) {
                button.action()
                return
            }
        }
    }

    private fun panelHeight(count: Int) = HEADER + count * ROW_HEIGHT + (count - 1) * GAP + INSET
    private fun top(h: Float, count: Int) = (h - panelHeight(count)) / 2f

    private fun hit(w: Float, y: Float, mouseX: Float, mouseY: Float): Boolean {
        val x = (w - WIDTH) / 2f + INSET
        return mouseX in x..(w - x) && mouseY in y..(y + ROW_HEIGHT)
    }

    private companion object {
        const val WIDTH = 360f
        const val HEADER = 60f
        const val INSET = 20f
        const val ROW_HEIGHT = 44f
        const val GAP = 12f
    }
}
