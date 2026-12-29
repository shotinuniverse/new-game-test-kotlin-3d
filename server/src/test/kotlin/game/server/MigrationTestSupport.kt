package game.server

import game.server.auth.PasswordHash
import game.shared.WearSlot
import java.sql.Connection

internal const val LEGACY_TEST_USERNAME = "legacy_v21"
internal const val LEGACY_TEST_PASSWORD = "old-pass-123"
internal val LEGACY_ARMOR_SELECTOR_MASK: Int =
    1 or (1 shl (2 + WearSlot.HEAD.ordinal)) or (1 shl (20 + WearSlot.HANDS.ordinal))

/** Полноценная строка игрока на схеме V21: players + строки player_attributes и player_skills. */
internal fun insertFullV21Player(conn: Connection): Long {
    val hash = PasswordHash.hash(LEGACY_TEST_PASSWORD)
    conn.prepareStatement(
        """
        INSERT INTO players (
            username, password_hash, display_name, gold, xp, level, hp, x, y, z, yaw,
            session_token, session_expires_at, quest_step, quest_count, bell_quest, laboratory,
            wardrobe, pistol_loaded, leg_wound, arm_wound, sword_durability, pistol_durability
        ) VALUES (?, ?, ?, 180, 140, 2, 77, 3.25, 0.0, -4.5, 0.6, 'legacy-active-session-token',
            TIMESTAMP '2030-01-02 03:04:05', 2, 5, 1, 0, ?, FALSE, 0, 0, 73, 61)
        """.trimIndent(),
    ).use { ps ->
        ps.setString(1, LEGACY_TEST_USERNAME)
        ps.setString(2, hash)
        ps.setString(3, "Legacy V21")
        ps.setInt(4, LEGACY_ARMOR_SELECTOR_MASK)
        ps.executeUpdate()
    }
    val id = conn.createStatement().executeQuery("SELECT id FROM players WHERE username = '$LEGACY_TEST_USERNAME'")
        .use { rs -> rs.next(); rs.getLong(1) }
    conn.createStatement().execute("INSERT INTO player_attributes (id, strength) VALUES ($id, 5)")
    conn.createStatement().execute("INSERT INTO player_skills (id, one_handed) VALUES ($id, 40)")
    return id
}
