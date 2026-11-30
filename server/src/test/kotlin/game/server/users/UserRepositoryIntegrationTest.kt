package game.server.users

import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.annotation.Transactional

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "GAME_DB_INTEGRATION_TEST", matches = "true")
@Transactional
class UserRepositoryIntegrationTest {
    @Autowired
    private lateinit var users: UserRepository

    @Test
    fun `create read update and delete a user`() {
        val user = User("Test", "Player", "test-${UUID.randomUUID()}", "test-password", "test@example.com")
        assertNull(users.get(user.username))
        assertEquals(user, users.create(user))
        assertEquals(user, users.get(user.username))

        val updated = user.copy(name = "Updated", surname = "Surname", password = "changed", email = "new@example.com")
        assertTrue(users.update(updated))
        assertEquals(updated, users.get(user.username))
        assertTrue(users.delete(user.username))
        assertNull(users.get(user.username))
        assertFalse(users.update(updated))
        assertFalse(users.delete(user.username))
    }
}
