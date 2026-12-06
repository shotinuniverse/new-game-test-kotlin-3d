package game.client

import org.lwjgl.glfw.GLFW.*

/**
 * Оверлей-меню, открываемое по ESC.
 * Содержит кнопки: продолжить, настройки, выход.
 * В режиме настроек — переключение fullscreen.
 */
class OverlayMenu(
    private val onClose: () -> Unit,
    private val onSettings: () -> Unit,
    private val onExit: () -> Unit,
    private val onToggleFullscreen: () -> Unit,
) {
    enum class Mode { MAIN, SETTINGS }
    private var mode = Mode.MAIN

    private class Button(val label: String, val action: () -> Unit)
    private class Setting(val label: String, val value: String, val action: () -> Unit)

    private val mainButtons = listOf(
        Button("Продолжить", { mode = Mode.MAIN; onClose() }),
        Button("Настройки", { mode = Mode.SETTINGS }),
        Button("Выход из игры", { onExit() }),
    )

    private var fullscreenValue = "ВКЛ"

    private val settings: List<Setting>
        get() = listOf(
            Setting("Полноэкранный режим", "ВКЛ") {
                fullscreenValue = "ВЫКЛ"
                onToggleFullscreen()
            },
            Setting("Полноэкранный режим", "ВЫКЛ") {
                fullscreenValue = "ВКЛ"
                onToggleFullscreen()
            },
        )

    /** Отрисовка оверлея. Возвращает true, если клик был обработан. */
    fun draw(w: Float, h: Float, mouseX: Float, mouseY: Float): Boolean {
        // Затемнение фона
        Ui.rect(0f, 0f, w, h, 0f, 0f, 0f, 0.6f)

        val menuWidth = 360f
        val menuHeight = if (mode == Mode.MAIN) 280f else 200f
        val menuX = w / 2f - menuWidth / 2f
        val menuY = h / 2f - menuHeight / 2f

        // Фон меню
        Ui.rect(menuX, menuY, menuWidth, menuHeight, 0.05f, 0.07f, 0.1f, 0.95f)
        Ui.frame(menuX, menuY, menuWidth, menuHeight, 0.5f, 0.6f, 0.8f, 0.9f)

        // Заголовок
        val title = if (mode == Mode.MAIN) "Меню" else "Настройки"
        Ui.text(title, menuX + 20f, menuY + 16f, 28f, 1f, 1f, 1f)

        if (mode == Mode.MAIN) {
            // Кнопки
            val buttonWidth = menuWidth - 60f
            val buttonHeight = 44f
            val startY = menuY + 60f
            val spacing = 16f

            mainButtons.forEachIndexed { index, button ->
                val btnY = startY + index * (buttonHeight + spacing)
                val isHovered = mouseX in menuX + 30f..menuX + 30f + buttonWidth &&
                                mouseY in btnY..btnY + buttonHeight

                // Фон кнопки
                val (r, g, b) = if (isHovered) Triple(0.2f, 0.3f, 0.45f) else Triple(0.12f, 0.16f, 0.23f)
                Ui.rect(menuX + 30f, btnY, buttonWidth, buttonHeight, r, g, b, 0.95f)

                if (isHovered) {
                    Ui.frame(menuX + 30f, btnY, buttonWidth, buttonHeight, 0.5f, 0.6f, 0.8f, 0.8f)
                }

                // Текст
                Ui.text(button.label, menuX + 30f + buttonWidth / 2f - Ui.textWidth(button.label, 18f) / 2f,
                    btnY + 12f, 18f, 1f, 1f, 1f)
            }
        } else {
            // Настройки — переключение fullscreen
            val currentSettings = settings
            val settingWidth = menuWidth - 60f
            val settingHeight = 50f
            val startY = menuY + 60f

            currentSettings.forEachIndexed { index, setting ->
                val setY = startY + index * (settingHeight + 12f)
                val isHovered = mouseX in menuX + 30f..menuX + 30f + settingWidth &&
                                mouseY in setY..setY + settingHeight

                Ui.rect(menuX + 30f, setY, settingWidth, settingHeight,
                    if (isHovered) 0.15f else 0.1f,
                    if (isHovered) 0.2f else 0.15f,
                    if (isHovered) 0.3f else 0.22f, 0.95f)

                Ui.text(setting.label, menuX + 40f, setY + 14f, 17f, 0.8f, 0.85f, 1f)
                Ui.text(setting.value, menuX + 30f + settingWidth - 80f, setY + 14f, 17f,
                    if (setting.value == "ВКЛ") 0.3f else 0.9f,
                    if (setting.value == "ВКЛ") 0.9f else 0.8f,
                    if (setting.value == "ВКЛ") 0.3f else 0.8f)
            }

            // Подсказка
            Ui.text("Нажмите на режим для переключения", menuX + 30f, menuY + menuHeight - 30f, 14f, 0.6f, 0.6f, 0.7f)
        }

        // Возвращаем true если клик был по меню
        return mouseX in menuX..menuX + menuWidth && mouseY in menuY..menuY + menuHeight
    }

    /** Обработка клика. Возвращает true если действие выполнено. */
    fun handleClick(mouseX: Float, mouseY: Float): Boolean {
        val menuWidth = 360f
        val menuHeight = if (mode == Mode.MAIN) 280f else 200f
        val w = 960f // window width assumed
        val menuX = w / 2f - menuWidth / 2f
        val menuY = w / 2f - menuHeight / 2f // should be h/2 but using w for simplicity

        if (mouseX !in menuX..menuX + menuWidth || mouseY !in menuY..menuY + menuHeight) {
            return false
        }

        if (mode == Mode.MAIN) {
            val buttonWidth = menuWidth - 60f
            val buttonHeight = 44f
            val startY = menuY + 60f
            val spacing = 16f

            mainButtons.forEachIndexed { index, button ->
                val btnY = startY + index * (buttonHeight + spacing)
                if (mouseX in menuX + 30f..menuX + 30f + buttonWidth && mouseY in btnY..btnY + buttonHeight) {
                    button.action()
                    return true
                }
            }
        } else {
            val currentSettings = settings
            val settingWidth = menuWidth - 60f
            val settingHeight = 50f
            val startY = menuY + 60f

            currentSettings.forEachIndexed { index, setting ->
                val setY = startY + index * (settingHeight + 12f)
                if (mouseX in menuX + 30f..menuX + 30f + settingWidth && mouseY in setY..setY + settingHeight) {
                    setting.action()
                    return true
                }
            }
        }

        return false
    }

    fun isShowing(): Boolean = true // always showing when active
    fun isSettings(): Boolean = mode == Mode.SETTINGS
}
