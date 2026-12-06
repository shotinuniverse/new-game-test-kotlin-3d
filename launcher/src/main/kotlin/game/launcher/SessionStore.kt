package game.launcher

import game.shared.KeyValues
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** Чья сессия сохранена в лаунчере. */
data class Account(val token: String, val username: String)

/**
 * Сохранённый вход: пока сессия жива на сервере, лаунчер входит без пароля.
 * Файл лежит в домашней папке и не зависит от каталога установки.
 */
class SessionStore(private val file: Path = defaultFile()) {

    fun load(): Account? = runCatching {
        if (!Files.isRegularFile(file)) return null
        val values = KeyValues.decode(Files.readString(file))
        Account(
            token = values["token"]?.takeIf { it.isNotEmpty() } ?: return null,
            username = values["username"].orEmpty(),
        )
    }.getOrNull()

    fun save(account: Account) {
        try {
            Files.createDirectories(file.parent)
            writeAtomically(file, KeyValues.encode(mapOf("token" to account.token, "username" to account.username)))
        } catch (unwritable: IOException) {
            System.err.println("Could not save the session: ${unwritable.message}")
        }
    }

    fun clear() = deleteQuietly(file)

    companion object {
        fun defaultFile(): Path = Path.of(System.getProperty("user.home"), ".game-launcher", "session.txt")
    }
}
