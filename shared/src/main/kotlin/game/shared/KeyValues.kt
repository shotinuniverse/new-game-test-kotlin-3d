package game.shared

/**
 * Простейший текстовый формат ответов сервера об аккаунтах и манифеста обновлений:
 * по строке `ключ=значение`. Значение — всё после первого `=`, без обрезки пробелов.
 */
object KeyValues {
    fun encode(values: Map<String, String>): String =
        values.entries.joinToString("\n", postfix = "\n") { "${it.key}=${it.value}" }

    /** Строки «ключ=значение» по порядку; ключ может повторяться (например, `note`). */
    fun lines(text: String): List<Pair<String, String>> =
        text.lineSequence()
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
            }
            .toList()

    fun decode(text: String): Map<String, String> = lines(text).toMap()

    fun decodeCredentials(text: String, withDisplayName: Boolean = false): Map<String, String>? {
        if (text.length > 4096) return null
        val values = mutableMapOf<String, String>()
        for (line in text.lineSequence().toList().dropLastWhile { it.isEmpty() }) {
            val separator = line.indexOf('=')
            if (separator < 1) return null
            val key = line.substring(0, separator)
            if (key != "username" && key != "password" && !(withDisplayName && key == "displayName")) return null
            if (values.put(key, line.substring(separator + 1)) != null) return null
        }
        return values
    }
}
