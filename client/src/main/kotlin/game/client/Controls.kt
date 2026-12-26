package game.client

import org.lwjgl.glfw.GLFW.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties

internal const val ATTACK = -2
internal const val BLOCK = -3

internal class Controls(private val path: Path = Path.of(System.getProperty("user.home"), ".game-client", "controls.properties")) {
    // Logical codes stay constant so the same action handles press, hold and release.
    val actions = linkedMapOf(
        GLFW_KEY_W to "Вперёд", GLFW_KEY_S to "Назад", GLFW_KEY_A to "Влево", GLFW_KEY_D to "Вправо",
        GLFW_KEY_SPACE to "Прыжок", GLFW_KEY_LEFT_SHIFT to "Бег", GLFW_KEY_C to "Присесть",
        GLFW_KEY_E to "Взаимодействие", GLFW_KEY_Q to "Уклонение", ATTACK to "Атака / выстрел", BLOCK to "Блок",
        GLFW_KEY_R to "Перезарядка", GLFW_KEY_X to "Убрать оружие", GLFW_KEY_F11 to "Полный экран",
        GLFW_KEY_F6 to "Качество графики",
        GLFW_KEY_F1 to "Стойка: натиск", GLFW_KEY_F2 to "Стойка: оборона", GLFW_KEY_F3 to "Стойка: равновесие",
        GLFW_KEY_I to "Инвентарь", GLFW_KEY_K to "Атрибуты", GLFW_KEY_J to "Журнал", GLFW_KEY_M to "Карта",
        GLFW_KEY_1 to "Меч / покупка 1", GLFW_KEY_2 to "Пистолет / покупка 2",
    ).apply {
        for (n in 3..7) put(GLFW_KEY_0 + n, "Пояс / покупка $n")
        for (n in listOf(8, 9, 0)) put(GLFW_KEY_0 + n, "Пояс $n")
    }

    fun slotLabel(index: Int) = label(GLFW_KEY_0 + (index + 1) % 10).substringBefore(" / ")

    private val defaults = actions.keys.associateWith { it }
    private var keys = defaults
    init {
        runCatching {
            val saved = Properties()
            Files.newInputStream(path).use { saved.load(it) }
            val loaded = linkedMapOf<Int,Int>()
            for (id in defaults.keys) saved.getProperty(id.toString())?.let { loaded[id] = it.toInt() }
            for (id in defaults.keys.filter { it !in loaded }) {
                loaded[id] = (listOf(id) + (GLFW_KEY_A..GLFW_KEY_Z)).first { it !in loaded.values }
            }
            if (loaded.values.distinct().size == loaded.size && loaded.all { (id, key) -> valid(id, key) }) keys = loaded
        }
    }

    private fun valid(id: Int, key: Int) = id in actions && (
        key in GLFW_KEY_SPACE..GLFW_KEY_LAST && key != GLFW_KEY_ESCAPE ||
            id in listOf(ATTACK, BLOCK) && key in (-2 - GLFW_MOUSE_BUTTON_LAST)..-2)

    fun action(key: Int): Int? = keys.entries.firstOrNull { it.value == key }?.key ?: when (key) {
        GLFW_KEY_RIGHT_SHIFT -> GLFW_KEY_LEFT_SHIFT.takeIf { keys[it] == it }
        in GLFW_KEY_KP_0..GLFW_KEY_KP_9 -> (GLFW_KEY_0 + key - GLFW_KEY_KP_0).takeIf { keys[it] == it }
        else -> null
    }

    fun blockHeld(window: Long): Boolean {
        val key = keys.getValue(BLOCK)
        return if (key < 0) glfwGetMouseButton(window, -2 - key) == GLFW_PRESS
        else glfwGetKey(window, key) == GLFW_PRESS
    }

    fun assign(id: Int, key: Int): String? {
        if (!valid(id, key)) return "Выберите клавишу клавиатуры"
        val other = keys.entries.firstOrNull { it.value == key && it.key != id }
        if (other != null) return "Уже назначено — " + actions[other.key]
        return save(keys + (id to key))
    }

    fun reset() = save(defaults)

    private fun save(next: Map<Int, Int>): String? = try {
        Files.createDirectories(path.parent)
        val temp = path.resolveSibling(path.fileName.toString() + ".tmp")
        val data = Properties()
        next.forEach { (id, key) -> data.setProperty(id.toString(), key.toString()) }
        Files.newOutputStream(temp).use { data.store(it, null) }
        Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING)
        keys = next
        null
    } catch (_: java.io.IOException) {
        "Не удалось сохранить настройки"
    }

    fun label(id: Int): String = when (val key = keys.getValue(id)) {
        ATTACK -> "ЛКМ"
        BLOCK -> "ПКМ"
        in -9..-4 -> "Мышь " + (-1 - key)
        GLFW_KEY_SPACE -> "Пробел"
        GLFW_KEY_LEFT_SHIFT -> if (action(GLFW_KEY_RIGHT_SHIFT) == id) "Shift" else "Лев. Shift"
        GLFW_KEY_RIGHT_SHIFT -> "Прав. Shift"
        GLFW_KEY_LEFT_CONTROL -> "Лев. Ctrl"
        GLFW_KEY_RIGHT_CONTROL -> "Прав. Ctrl"
        GLFW_KEY_LEFT_ALT -> "Лев. Alt"
        GLFW_KEY_RIGHT_ALT -> "Прав. Alt"
        GLFW_KEY_ENTER -> "Enter"
        GLFW_KEY_TAB -> "Tab"
        GLFW_KEY_BACKSPACE -> "Backspace"
        GLFW_KEY_UP -> "Вверх"
        GLFW_KEY_DOWN -> "Вниз"
        GLFW_KEY_LEFT -> "Влево"
        GLFW_KEY_RIGHT -> "Вправо"
        in GLFW_KEY_F1..GLFW_KEY_F25 -> "F" + (key - GLFW_KEY_F1 + 1)
        in GLFW_KEY_KP_0..GLFW_KEY_KP_9 -> "Num " + (key - GLFW_KEY_KP_0)
        in GLFW_KEY_0..GLFW_KEY_9 -> {
            val num = key - GLFW_KEY_0
            if (action(GLFW_KEY_KP_0 + num) == id) "$num / Num $num" else num.toString()
        }
        in GLFW_KEY_A..GLFW_KEY_Z -> key.toChar().toString()
        GLFW_KEY_DELETE -> "Delete"
        GLFW_KEY_INSERT -> "Insert"
        GLFW_KEY_HOME -> "Home"
        GLFW_KEY_END -> "End"
        GLFW_KEY_PAGE_UP -> "Page Up"
        GLFW_KEY_PAGE_DOWN -> "Page Down"
        GLFW_KEY_CAPS_LOCK -> "Caps Lock"
        GLFW_KEY_KP_ENTER -> "Num Enter"
        else -> glfwGetKeyName(key, 0)?.uppercase() ?: "Код $key"
    }
}
