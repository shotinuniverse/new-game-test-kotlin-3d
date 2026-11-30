package game.server.users

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository

@Repository
class UserRepository(private val jdbc: JdbcTemplate) {
    private val rowMapper = RowMapper { row, _ ->
        User(
            name = row.getString("name"),
            surname = row.getString("surname"),
            username = row.getString("username"),
            password = row.getString("password"),
            email = row.getString("email"),
        )
    }

    fun create(user: User): User = jdbc.queryForObject(
        """
        INSERT INTO users (name, surname, username, password, email)
        VALUES (?, ?, ?, ?, ?)
        RETURNING name, surname, username, password, email
        """.trimIndent(),
        rowMapper,
        user.name, user.surname, user.username, user.password, user.email,
    )!!

    fun get(username: String): User? = jdbc.query(
        "SELECT name, surname, username, password, email FROM users WHERE username = ?",
        rowMapper,
        username,
    ).singleOrNull()

    fun update(user: User): Boolean = jdbc.update(
        "UPDATE users SET name = ?, surname = ?, password = ?, email = ? WHERE username = ?",
        user.name, user.surname, user.password, user.email, user.username,
    ) == 1

    fun delete(username: String): Boolean = jdbc.update(
        "DELETE FROM users WHERE username = ?",
        username,
    ) == 1
}
