package game.server.repositories

import game.server.entities.Player
import game.server.entities.PlayerAttributes
import game.server.entities.PlayerSkills
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Optional

@Repository
class JdbcPlayerRepository(jdbc: JdbcTemplate) : PlayerRepository {
    private val named = NamedParameterJdbcTemplate(jdbc)

    private val selectSql = buildString {
        append("SELECT p.*")
        ATTR_COLS.forEach { append(", a.").append(it) }
        SKILL_COLS.forEach { append(", s.").append(it) }
        append(" FROM players p JOIN player_attributes a ON a.id = p.id JOIN player_skills s ON s.id = p.id")
    }

    override fun findById(id: Long): Optional<Player> =
        Optional.ofNullable(named.query("$selectSql WHERE p.id = :id", MapSqlParameterSource("id", id), playerMapper).firstOrNull())

    override fun findByUsernameIgnoreCase(username: String): Player? =
        named.query("$selectSql WHERE LOWER(p.username) = LOWER(:username)", MapSqlParameterSource("username", username), playerMapper).firstOrNull()

    override fun existsByUsernameIgnoreCase(username: String): Boolean =
        (named.queryForObject(
            "SELECT COUNT(*) FROM players WHERE LOWER(username) = LOWER(:username)",
            MapSqlParameterSource("username", username),
            Long::class.java,
        ) ?: 0L) > 0L

    override fun findBySessionToken(sessionToken: String): Player? =
        named.query("$selectSql WHERE p.session_token = :token", MapSqlParameterSource("token", sessionToken), playerMapper).firstOrNull()

    override fun save(player: Player): Player {
        if (player.id == 0L) {
            val keyHolder = GeneratedKeyHolder()
            named.update(
                """
                INSERT INTO players (
                    username, password_hash, display_name, email, created_at, last_login,
                    gold, xp, learned_skills, pistol_loaded, quest_step, bell_quest, laboratory,
                    quest_count, wardrobe, level, hp, x, y, z, yaw, session_token, session_expires_at,
                    leg_wound, arm_wound, leg_bleed, arm_bleed, leg_bleed_rate, arm_bleed_rate,
                    sword_durability, pistol_durability
                ) VALUES (
                    :username, :passwordHash, :displayName, :email, :createdAt, :lastLogin,
                    :gold, :xp, :learnedSkills, :pistolLoaded, :questStep, :bellQuest, :laboratory,
                    :questCount, :wardrobe, :level, :hp, :x, :y, :z, :yaw, :sessionToken, :sessionExpiresAt,
                    :legWound, :armWound, :legBleed, :armBleed, :legBleedRate, :armBleedRate,
                    :swordDurability, :pistolDurability
                )
                """.trimIndent(),
                params(player),
                keyHolder,
                arrayOf("id"),
            )
            val id = checkNotNull(keyHolder.key?.toLong()) { "Generated player id is null" }
            upsertAttributes(id, player.attributes)
            upsertSkills(id, player.skills)
            return player.copy(id = id)
        }
        named.update(
            """
            UPDATE players SET
                username = :username, password_hash = :passwordHash, display_name = :displayName, email = :email,
                last_login = :lastLogin, gold = :gold, xp = :xp, learned_skills = :learnedSkills,
                pistol_loaded = :pistolLoaded, quest_step = :questStep, bell_quest = :bellQuest,
                laboratory = :laboratory, quest_count = :questCount, wardrobe = :wardrobe, level = :level,
                hp = :hp, x = :x, y = :y, z = :z, yaw = :yaw,
                leg_wound = :legWound, arm_wound = :armWound, leg_bleed = :legBleed, arm_bleed = :armBleed,
                leg_bleed_rate = :legBleedRate, arm_bleed_rate = :armBleedRate,
                sword_durability = :swordDurability, pistol_durability = :pistolDurability
            WHERE id = :id
            """.trimIndent(),
            params(player).addValue("id", player.id),
        )
        upsertAttributes(player.id, player.attributes)
        upsertSkills(player.id, player.skills)
        return player
    }

    private fun upsertAttributes(id: Long, a: PlayerAttributes) {
        if (saveAttributes(id, a) == 0) insertAttributes(id, a)
    }

    private fun upsertSkills(id: Long, s: PlayerSkills) {
        if (saveSkills(id, s) == 0) insertSkills(id, s)
    }

    private fun attrParams(id: Long, a: PlayerAttributes) = MapSqlParameterSource().apply {
        addValue("id", id)
        ATTR_COLS.zip(attrValues(a)).forEach { (col, value) -> addValue(col, value) }
    }

    private fun skillParams(id: Long, s: PlayerSkills) = MapSqlParameterSource().apply {
        addValue("id", id)
        SKILL_COLS.zip(skillValues(s)).forEach { (col, value) -> addValue(col, value) }
    }

    private fun saveAttributes(id: Long, a: PlayerAttributes): Int = named.update(
        "UPDATE player_attributes SET ${ATTR_COLS.joinToString(", ") { "$it = :$it" }} WHERE id = :id",
        attrParams(id, a),
    )

    private fun insertAttributes(id: Long, a: PlayerAttributes) {
        val cols = ATTR_COLS.joinToString(", ")
        val binds = ATTR_COLS.joinToString(", ") { ":$it" }
        named.update("INSERT INTO player_attributes (id, $cols) VALUES (:id, $binds)", attrParams(id, a))
    }

    private fun saveSkills(id: Long, s: PlayerSkills): Int = named.update(
        "UPDATE player_skills SET ${SKILL_COLS.joinToString(", ") { "$it = :$it" }} WHERE id = :id",
        skillParams(id, s),
    )

    private fun insertSkills(id: Long, s: PlayerSkills) {
        val cols = SKILL_COLS.joinToString(", ")
        val binds = SKILL_COLS.joinToString(", ") { ":$it" }
        named.update("INSERT INTO player_skills (id, $cols) VALUES (:id, $binds)", skillParams(id, s))
    }

    override fun savePosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int = named.update(
        "UPDATE players SET x = :x, y = :y, z = :z, yaw = :yaw WHERE id = :id",
        MapSqlParameterSource()
            .addValue("id", id).addValue("x", x).addValue("y", y).addValue("z", z).addValue("yaw", yaw),
    )

    override fun saveSession(id: Long, token: String, expiresAt: Instant, lastLogin: ZonedDateTime): Int = named.update(
        "UPDATE players SET session_token = :token, session_expires_at = :expiresAt, last_login = :lastLogin WHERE id = :id",
        MapSqlParameterSource()
            .addValue("id", id)
            .addValue("token", token)
            .addValue("expiresAt", Timestamp.from(expiresAt))
            .addValue("lastLogin", Timestamp.from(lastLogin.toInstant())),
    )

    override fun clearSession(token: String): Int = named.update(
        "UPDATE players SET session_token = NULL, session_expires_at = NULL WHERE session_token = :token",
        MapSqlParameterSource("token", token),
    )

    override fun updateWallet(id: Long, gold: Int): Int = named.update(
        "UPDATE players SET gold = :gold WHERE id = :id",
        MapSqlParameterSource("id", id).addValue("gold", gold),
    )

    override fun updateVitals(id: Long, hp: Int): Int = named.update(
        "UPDATE players SET hp = :hp WHERE id = :id",
        MapSqlParameterSource("id", id).addValue("hp", hp),
    )

    override fun updateWounds(
        id: Long, legWound: Float, armWound: Float, legBleed: Float, armBleed: Float,
        legBleedRate: Float, armBleedRate: Float,
    ): Int = named.update(
        """
        UPDATE players SET leg_wound = :legWound, arm_wound = :armWound, leg_bleed = :legBleed,
            arm_bleed = :armBleed, leg_bleed_rate = :legBleedRate, arm_bleed_rate = :armBleedRate
        WHERE id = :id
        """.trimIndent(),
        MapSqlParameterSource("id", id)
            .addValue("legWound", legWound).addValue("armWound", armWound)
            .addValue("legBleed", legBleed).addValue("armBleed", armBleed)
            .addValue("legBleedRate", legBleedRate).addValue("armBleedRate", armBleedRate),
    )

    override fun updateProgressValues(id: Long, xp: Int, level: Int): Int = named.update(
        "UPDATE players SET xp = :xp, level = :level WHERE id = :id",
        MapSqlParameterSource("id", id).addValue("xp", xp).addValue("level", level),
    )

    override fun updateQuestState(id: Long, questStep: Int, questCount: Int, bellQuest: Int, laboratory: Int): Int =
        named.update(
            "UPDATE players SET quest_step = :questStep, quest_count = :questCount, bell_quest = :bellQuest, laboratory = :laboratory WHERE id = :id",
            MapSqlParameterSource("id", id)
                .addValue("questStep", questStep).addValue("questCount", questCount)
                .addValue("bellQuest", bellQuest).addValue("laboratory", laboratory),
        )

    override fun updateGear(id: Long, wardrobe: Int, pistolLoaded: Boolean, swordDurability: Int, pistolDurability: Int): Int =
        named.update(
            "UPDATE players SET wardrobe = :wardrobe, pistol_loaded = :pistolLoaded, sword_durability = :swordDurability, pistol_durability = :pistolDurability WHERE id = :id",
            MapSqlParameterSource("id", id)
                .addValue("wardrobe", wardrobe).addValue("pistolLoaded", pistolLoaded)
                .addValue("swordDurability", swordDurability).addValue("pistolDurability", pistolDurability),
        )

    override fun updateAttributes(id: Long, attributes: PlayerAttributes): Int = saveAttributes(id, attributes)

    override fun updateSkills(id: Long, skills: PlayerSkills): Int = saveSkills(id, skills)

    private fun params(p: Player) = MapSqlParameterSource()
        .addValue("username", p.username)
        .addValue("passwordHash", p.passwordHash)
        .addValue("displayName", p.displayName)
        .addValue("email", p.email)
        .addValue("createdAt", Timestamp.from(p.createdAt.toInstant()))
        .addValue("lastLogin", p.lastLogin?.let { Timestamp.from(it.toInstant()) })
        .addValue("gold", p.gold)
        .addValue("xp", p.xp)
        .addValue("learnedSkills", p.learnedSkills)
        .addValue("pistolLoaded", p.pistolLoaded)
        .addValue("questStep", p.questStep)
        .addValue("bellQuest", p.bellQuest)
        .addValue("laboratory", p.laboratory)
        .addValue("questCount", p.questCount)
        .addValue("wardrobe", p.wardrobe)
        .addValue("level", p.level)
        .addValue("hp", p.hp)
        .addValue("x", p.x)
        .addValue("y", p.y)
        .addValue("z", p.z)
        .addValue("yaw", p.yaw)
        .addValue("sessionToken", p.sessionToken)
        .addValue("sessionExpiresAt", p.sessionExpiresAt?.let(Timestamp::from))
        .addValue("legWound", p.legWound)
        .addValue("armWound", p.armWound)
        .addValue("legBleed", p.legBleed)
        .addValue("armBleed", p.armBleed)
        .addValue("legBleedRate", p.legBleedRate)
        .addValue("armBleedRate", p.armBleedRate)
        .addValue("swordDurability", p.swordDurability)
        .addValue("pistolDurability", p.pistolDurability)

    private val playerMapper = RowMapper { r, _ ->
        val av = ATTR_COLS.map { r.getInt(it) }
        val sv = SKILL_COLS.map { r.getInt(it) }
        Player(
            id = r.getLong("id"),
            username = r.getString("username"),
            passwordHash = r.getString("password_hash"),
            displayName = r.getString("display_name"),
            email = r.getString("email"),
            createdAt = ZonedDateTime.ofInstant(r.getTimestamp("created_at").toInstant(), ZoneOffset.UTC),
            lastLogin = r.getTimestamp("last_login")?.let { ZonedDateTime.ofInstant(it.toInstant(), ZoneOffset.UTC) },
            gold = r.getInt("gold"),
            xp = r.getInt("xp"),
            learnedSkills = r.getInt("learned_skills"),
            pistolLoaded = r.getBoolean("pistol_loaded"),
            attributes = PlayerAttributes(
                av[0], av[1], av[2], av[3], av[4], av[5], av[6], av[7], av[8],
            ),
            skills = PlayerSkills(
                sv[0], sv[1], sv[2], sv[3], sv[4], sv[5], sv[6], sv[7], sv[8], sv[9],
                sv[10], sv[11], sv[12], sv[13], sv[14], sv[15], sv[16], sv[17], sv[18], sv[19],
                sv[20], sv[21], sv[22], sv[23], sv[24], sv[25], sv[26], sv[27], sv[28], sv[29],
                sv[30], sv[31], sv[32], sv[33], sv[34], sv[35], sv[36], sv[37], sv[38], sv[39],
                sv[40], sv[41], sv[42], sv[43], sv[44], sv[45], sv[46], sv[47], sv[48], sv[49], sv[50],
            ),
            questStep = r.getInt("quest_step"),
            bellQuest = r.getInt("bell_quest"),
            laboratory = r.getInt("laboratory"),
            questCount = r.getInt("quest_count"),
            wardrobe = r.getInt("wardrobe"),
            level = r.getInt("level"),
            hp = r.getInt("hp"),
            x = r.getFloat("x"),
            y = r.getFloat("y"),
            z = r.getFloat("z"),
            yaw = r.getFloat("yaw"),
            sessionToken = r.getString("session_token"),
            sessionExpiresAt = r.getTimestamp("session_expires_at")?.toInstant(),
            legWound = r.getFloat("leg_wound"),
            armWound = r.getFloat("arm_wound"),
            legBleed = r.getFloat("leg_bleed"),
            armBleed = r.getFloat("arm_bleed"),
            legBleedRate = r.getFloat("leg_bleed_rate"),
            armBleedRate = r.getFloat("arm_bleed_rate"),
            swordDurability = r.getInt("sword_durability"),
            pistolDurability = r.getInt("pistol_durability"),
        )
    }

    private companion object {
        val ATTR_COLS = listOf(
            "strength", "dexterity", "intellect", "arcane_knowledge", "enlightenment", "charisma",
            "read_books", "conscience", "righteousness",
        )
        val SKILL_COLS = listOf(
            "one_handed", "one_handed_xp", "one_handed_reserve",
            "two_handed", "two_handed_xp", "two_handed_reserve",
            "pistols", "pistols_xp", "pistols_reserve",
            "long_guns", "long_guns_xp", "long_guns_reserve",
            "stealth", "stealth_xp", "stealth_reserve",
            "lockpicking", "lockpicking_xp", "lockpicking_reserve",
            "hardiness", "hardiness_xp", "hardiness_reserve",
            "eloquence", "eloquence_xp", "eloquence_reserve",
            "trade", "trade_xp", "trade_reserve",
            "brewing", "brewing_xp", "brewing_reserve",
            "light_armor", "light_armor_xp", "light_armor_reserve",
            "medium_armor", "medium_armor_xp", "medium_armor_reserve",
            "alchemical_protection", "alchemical_protection_xp", "alchemical_protection_reserve",
            "riding", "riding_xp", "riding_reserve",
            "bombs", "bombs_xp", "bombs_reserve",
            "gathering", "gathering_xp", "gathering_reserve",
            "engineering", "engineering_xp", "engineering_reserve",
        )

        fun attrValues(a: PlayerAttributes) = listOf(
            a.strength, a.dexterity, a.intellect, a.arcaneKnowledge, a.enlightenment, a.charisma,
            a.readBooks, a.conscience, a.righteousness,
        )

        fun skillValues(s: PlayerSkills) = listOf(
            s.oneHanded, s.oneHandedXp, s.oneHandedReserve,
            s.twoHanded, s.twoHandedXp, s.twoHandedReserve,
            s.pistols, s.pistolsXp, s.pistolsReserve,
            s.longGuns, s.longGunsXp, s.longGunsReserve,
            s.stealth, s.stealthXp, s.stealthReserve,
            s.lockpicking, s.lockpickingXp, s.lockpickingReserve,
            s.hardiness, s.hardinessXp, s.hardinessReserve,
            s.eloquence, s.eloquenceXp, s.eloquenceReserve,
            s.trade, s.tradeXp, s.tradeReserve,
            s.brewing, s.brewingXp, s.brewingReserve,
            s.lightArmor, s.lightArmorXp, s.lightArmorReserve,
            s.mediumArmor, s.mediumArmorXp, s.mediumArmorReserve,
            s.alchemicalProtection, s.alchemicalProtectionXp, s.alchemicalProtectionReserve,
            s.riding, s.ridingXp, s.ridingReserve,
            s.bombs, s.bombsXp, s.bombsReserve,
            s.gathering, s.gatheringXp, s.gatheringReserve,
            s.engineering, s.engineeringXp, s.engineeringReserve,
        )
    }
}
