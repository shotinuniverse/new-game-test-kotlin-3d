package game.server

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DatabaseProfileTest {
    @Test
    fun `explicit profile is recognized from environment property and arguments`() {
        assertFalse(DatabaseProfile.isProfileExplicitlySet(emptyArray(), env = { null }, systemProperty = { null }))
        assertFalse(
            DatabaseProfile.isProfileExplicitlySet(
                arrayOf("--spring.profiles.active="),
                env = { "  " },
                systemProperty = { "" },
            ),
        )
        assertTrue(
            DatabaseProfile.isProfileExplicitlySet(
                emptyArray(),
                env = { "postgres" },
                systemProperty = { null },
            ),
        )
        assertTrue(
            DatabaseProfile.isProfileExplicitlySet(
                emptyArray(),
                env = { null },
                systemProperty = { "h2" },
            ),
        )
        assertTrue(
            DatabaseProfile.isProfileExplicitlySet(
                arrayOf("--spring.profiles.active=postgres"),
                env = { null },
                systemProperty = { null },
            ),
        )
    }

    @Test
    fun `unreachable postgres falls back to built-in h2`() {
        val env = mapOf(
            "GAME_DB_URL" to "jdbc:postgresql://127.0.0.1:1/game",
            "GAME_DB_USER" to "postgres",
            "GAME_DB_PASSWORD" to "postgres",
        )
        assertFalse(DatabaseProfile.isPostgresAvailable { key -> env[key] })
    }
}
