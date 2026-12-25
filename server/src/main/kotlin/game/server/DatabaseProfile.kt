package game.server

import java.sql.DriverManager
import java.util.Properties

/**
 * Выбирает PostgreSQL, только если он реально принимает подключение
 * с параметрами профиля postgres. Иначе сервер остаётся на встроенной H2.
 */
object DatabaseProfile {
    const val POSTGRES = "postgres"

    private const val DEFAULT_URL = "jdbc:postgresql://127.0.0.1:5432/game"
    private const val DEFAULT_USER = "postgres"
    private const val DEFAULT_PASSWORD = "postgres"
    private const val PROBE_TIMEOUT_SECONDS = 2

    fun isPostgresAvailable(env: (String) -> String? = System::getenv): Boolean {
        val url = env("GAME_DB_URL")?.takeIf { it.isNotBlank() } ?: DEFAULT_URL
        val user = env("GAME_DB_USER")?.takeIf { it.isNotBlank() } ?: DEFAULT_USER
        val password = env("GAME_DB_PASSWORD") ?: DEFAULT_PASSWORD
        return try {
            Class.forName("org.postgresql.Driver")
            DriverManager.setLoginTimeout(PROBE_TIMEOUT_SECONDS)
            val props = Properties().apply {
                setProperty("user", user)
                setProperty("password", password)
                setProperty("connectTimeout", PROBE_TIMEOUT_SECONDS.toString())
                setProperty("socketTimeout", PROBE_TIMEOUT_SECONDS.toString())
            }
            DriverManager.getConnection(url, props).use { connection ->
                connection.isValid(PROBE_TIMEOUT_SECONDS)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isProfileExplicitlySet(
        args: Array<String>,
        env: (String) -> String? = System::getenv,
        systemProperty: (String) -> String? = System::getProperty,
    ): Boolean {
        val values = buildList {
            systemProperty("spring.profiles.active")?.let(::add)
            env("SPRING_PROFILES_ACTIVE")?.let(::add)
            args.filter { it.startsWith("--spring.profiles.active=") }.forEach {
                add(it.substringAfter("--spring.profiles.active="))
            }
        }
        return values.any { it.isNotBlank() }
    }
}
