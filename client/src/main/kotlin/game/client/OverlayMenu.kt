package game.client

import org.lwjgl.opengl.GL11.*

internal class OverlayMenu(
    private val mainMenu: Boolean,
    private val onContinue: () -> Unit,
    private val onNetwork: () -> Unit,
    private val onReturnToMenu: () -> Unit,
    private val onExit: () -> Unit,
    private val graphics: GraphicsOptions,
    private val onChangeResolution: () -> Unit,
    private val onToggleFullscreen: () -> Unit,
) {
    val controls = ControlsMenu(Controls())
    private val sound = SoundMenu()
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
                Button("Управление", controls::show),
                Button("Звук") { sound.open = true },
                Button("Назад") { settingsOpen = false },
            )
        } else {
            buildList {
                add(Button(if (mainMenu) "Играть" else "Продолжить", onContinue))
                if (mainMenu) add(Button("Играть по сети", onNetwork))
                add(Button("Настройки") { settingsOpen = true })
                if (!mainMenu) add(Button("Выйти в меню", onReturnToMenu))
                add(Button("Выход", onExit))
            }
        }

    fun escape() {
        when {
            sound.open -> sound.open = false
            controls.open -> controls.back()
            settingsOpen -> settingsOpen = false
            mainMenu -> onExit()
            else -> onContinue()
        }
    }

    private fun scale(w: Float, h: Float) = minOf(1.25f, w / 680f, h / 500f)
    private fun top(h: Float, count: Int, scale: Float) = (h - (122f + count * 57f) * scale) / 2f

    private fun rowAt(w: Float, h: Float, x: Float, y: Float, count: Int): Int {
        val k = scale(w,h)
        if (x !in w*0.074f..(w*0.074f + 320f*k)) return -1
        val offset = (y - top(h,count,k))/k - 112f
        return if (offset >= 0f && offset % 57f < 46f) (offset/57f).toInt() else -1
    }

    fun draw(w: Float, h: Float, mouseX: Float, mouseY: Float) {
        if (sound.open) return sound.layout(w,h,mouseX,mouseY,false)
        if (controls.open) return controls.layout(w, h, mouseX, mouseY, click = false)
        val rows = buttons
        val k = scale(w,h)
        val x = w*0.074f
        val y = top(h,rows.size,k)
        val selected = rowAt(w,h,mouseX,mouseY,rows.size)
        if (!mainMenu) Ui.rect(0f,0f,w,h,0.02f,0.015f,0.03f,0.47f)
        glBegin(GL_QUAD_STRIP)
        for (i in 0..16) {
            val fraction = i/16f
            glColor4f(0.028f,0.022f,0.039f,0.98f*(1f-fraction)*(1f-fraction))
            glVertex2f(w*fraction,0f)
            glVertex2f(w*fraction,h)
        }
        glEnd()
        val title = when {
            settingsOpen -> "Настройки"
            mainMenu -> "Туманные земли"
            else -> "Пауза"
        }
        Ui.text(if (mainMenu) "Г Л А В Н О Е   М Е Н Ю" else "Т У М А Н Н Ы Е   З Е М Л И",
            x,y,12f*k,0.91f,0.71f,0.43f)
        Ui.text(title,x,y+23f*k,36f*k,1f,0.93f,0.8f)
        Ui.rect(x,y+85f*k,320f*k,k,0.86f,0.63f,0.34f,0.65f)
        rows.forEachIndexed { i, button ->
            val ry = y + (112f + 57f*i)*k
            val hot = selected == i
            Ui.rect(x,ry,320f*k,46f*k,if (hot) 0.36f else 0.065f,0.055f,0.078f,0.88f)
            if (hot) Ui.frame(x,ry,320f*k,46f*k,0.93f,0.73f,0.45f,0.85f)
            Ui.rect(x,ry,3f*k,46f*k,0.92f,0.7f,0.37f,if (hot || i == 0) 1f else 0.28f)
            Ui.text(button.label,x+(if (hot) 25f else 18f)*k,ry+12f*k,18f*k,1f,0.94f,0.84f)
        }
    }

    fun click(w: Float, h: Float, mouseX: Float, mouseY: Float) {
        if (sound.open) return sound.layout(w,h,mouseX,mouseY,true)
        if (controls.open) return controls.layout(w, h, mouseX, mouseY, click = true)
        val rows = buttons
        rows.getOrNull(rowAt(w,h,mouseX,mouseY,rows.size))?.action?.invoke()
    }
}
