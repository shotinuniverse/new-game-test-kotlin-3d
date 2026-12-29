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
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Optional

@Repository
class JdbcPlayerRepository(jdbc: JdbcTemplate) : PlayerRepository {
    private val named = NamedParameterJdbcTemplate(jdbc)

    private val selectSql = buildString {
        append(
            "SELECT p.id, p.username, p.password_hash, p.display_name, p.email, p.created_at, " +
                "COALESCE(pi.loaded, TRUE) AS pistol_loaded, " +
                "COALESCE(mi.durability, 100) AS sword_durability, COALESCE(pi.durability, 100) AS pistol_durability, " +
                "pe.melee_id, pe.pistol_id, pe.head_id, pe.shoulders_id, pe.padding_id, pe.chest_id, pe.wrists_id, pe.hands_id, pe.legs_id, pe.shins_id, pe.feet_id, " +
                "s.session_token, s.session_expires_at, s.last_login, " +
                "w.gold, v.hp, pr.xp, pr.level, pr.learned_skills, " +
                "q.quest_step, q.bell_quest, q.laboratory, q.quest_count, " +
                "pos.x, pos.y, pos.z, pos.yaw, p.city_x, p.city_y, p.city_z, p.city_yaw, " +
                "r.leg_wound, r.arm_wound, r.leg_bleed, r.arm_bleed, r.leg_bleed_rate, r.arm_bleed_rate",
        )
        ATTR_COLS.forEach { append(", a.").append(it) }
        SKILL_COLS.forEach { append(", sk.").append(it) }
        SLOT_NAMES.forEach { append(", pd.").append(it).append(" AS d_").append(it) }
        SLOT_NAMES.forEach { append(", ps.").append(it).append(" AS s_").append(it) }
        append(", pd.is_active AS d_active, ps.is_active AS s_active")
        append(
            " FROM players p" +
                " JOIN player_equipment pe ON pe.player_id = p.id" +
                " LEFT JOIN player_outfit_preset pd ON pd.player_id = p.id AND pd.outfit = 'DAILY'" +
                " LEFT JOIN player_outfit_preset ps ON ps.player_id = p.id AND ps.outfit = 'STEALTH'" +
                " LEFT JOIN inventory mi ON mi.id = pe.melee_id" +
                " LEFT JOIN inventory pi ON pi.id = pe.pistol_id" +
                " JOIN player_session s ON s.player_id = p.id" +
                " JOIN player_wallet w ON w.player_id = p.id" +
                " JOIN player_vitals v ON v.player_id = p.id" +
                " JOIN player_progress pr ON pr.player_id = p.id" +
                " JOIN player_quest_state q ON q.player_id = p.id" +
                " JOIN player_position pos ON pos.player_id = p.id" +
                " JOIN player_wounds r ON r.player_id = p.id" +
                " JOIN player_attributes a ON a.id = p.id" +
                " JOIN player_skills sk ON sk.id = p.id",
        )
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
        named.query("$selectSql WHERE s.session_token = :token", MapSqlParameterSource("token", sessionToken), playerMapper).firstOrNull()

    override fun findSessionState(id: Long): SessionState? =
        named.query(SESSION_SELECT + " WHERE s.player_id = :id", MapSqlParameterSource("id", id), sessionMapper).firstOrNull()

    override fun findSessionByToken(token: String): SessionState? =
        named.query(SESSION_SELECT + " WHERE s.session_token = :token", MapSqlParameterSource("token", token), sessionMapper).firstOrNull()

    @Transactional
    override fun save(player: Player): Player {
        if (player.id == 0L) {
            val keyHolder = GeneratedKeyHolder()
            named.update(
                "INSERT INTO players (username, password_hash, display_name, email, created_at) " +
                    "VALUES (:username, :passwordHash, :displayName, :email, :createdAt)",
                MapSqlParameterSource()
                    .addValue("username", player.username)
                    .addValue("passwordHash", player.passwordHash)
                    .addValue("displayName", player.displayName)
                    .addValue("email", player.email)
                    .addValue("createdAt", Timestamp.from(player.createdAt.toInstant())),
                keyHolder,
                arrayOf("id"),
            )
            val id = checkNotNull(keyHolder.key?.toLong()) { "Generated player id is null" }
            val pid = MapSqlParameterSource("id", id)
            named.update(
                "INSERT INTO player_session (player_id, session_token, session_expires_at, last_login) VALUES (:id, :token, :expiresAt, :lastLogin)",
                pid.addValue("token", player.sessionToken).addValue("expiresAt", player.sessionExpiresAt?.let(Timestamp::from))
                    .addValue("lastLogin", player.lastLogin?.let { Timestamp.from(it.toInstant()) }),
            )
            named.update("INSERT INTO player_position (player_id, x, y, z, yaw) VALUES (:id, :x, :y, :z, :yaw)",
                pid.addValue("x", player.x).addValue("y", player.y).addValue("z", player.z).addValue("yaw", player.yaw))
            named.update("INSERT INTO player_vitals (player_id, hp) VALUES (:id, :hp)", pid.addValue("hp", player.hp))
            named.update(
                "INSERT INTO player_wounds (player_id, leg_wound, arm_wound, leg_bleed, arm_bleed, leg_bleed_rate, arm_bleed_rate) " +
                    "VALUES (:id, :lw, :aw, :lb, :ab, :lbr, :abr)",
                pid.addValue("lw", player.legWound).addValue("aw", player.armWound)
                    .addValue("lb", player.legBleed).addValue("ab", player.armBleed)
                    .addValue("lbr", player.legBleedRate).addValue("abr", player.armBleedRate),
            )
            named.update("INSERT INTO player_wallet (player_id, gold) VALUES (:id, :gold)", pid.addValue("gold", player.gold))
            named.update("INSERT INTO player_progress (player_id, level, xp, learned_skills) VALUES (:id, :level, :xp, :ls)",
                pid.addValue("level", player.level).addValue("xp", player.xp).addValue("ls", player.learnedSkills))
            named.update(
                "INSERT INTO player_quest_state (player_id, quest_step, quest_count, bell_quest, laboratory) VALUES (:id, :qs, :qc, :bq, :lab)",
                pid.addValue("qs", player.questStep).addValue("qc", player.questCount)
                    .addValue("bq", player.bellQuest).addValue("lab", player.laboratory),
            )
            insertAttributes(id, player.attributes)
            insertSkills(id, player.skills)
            val meleeInvId = insertPersonalItem(id, "sword", player.swordDurability, null)
            val pistolInvId = insertPersonalItem(id, "pistol", player.pistolDurability, player.pistolLoaded)
            val eq = game.shared.PlayerEquipment(meleeId = meleeInvId, pistolId = pistolInvId)
            named.update(
                "INSERT INTO player_equipment (player_id, melee_id, pistol_id) VALUES (:pid, :m, :p)",
                MapSqlParameterSource("pid", id).addValue("m", meleeInvId).addValue("p", pistolInvId),
            )
            saveOutfitPresets(id, player.wardrobe)
            return player.copy(id = id, equipment = eq)
        }
        named.update(
            "UPDATE players SET username = :username, password_hash = :passwordHash, display_name = :displayName, email = :email WHERE id = :id",
            MapSqlParameterSource("id", player.id)
                .addValue("username", player.username).addValue("passwordHash", player.passwordHash)
                .addValue("displayName", player.displayName).addValue("email", player.email),
        )
        saveOutfitPresets(player.id, player.wardrobe)
        val pid = MapSqlParameterSource("id", player.id)
        named.update("UPDATE player_position SET x = :x, y = :y, z = :z, yaw = :yaw WHERE player_id = :id",
            pid.addValue("x", player.x).addValue("y", player.y).addValue("z", player.z).addValue("yaw", player.yaw))
        named.update("UPDATE player_vitals SET hp = :hp WHERE player_id = :id", pid.addValue("hp", player.hp))
        updateWounds(player.id, player.legWound, player.armWound, player.legBleed, player.armBleed, player.legBleedRate, player.armBleedRate)
        updateWallet(player.id, player.gold)
        updateProgressValues(player.id, player.xp, player.level)
        updateQuestState(player.id, player.questStep, player.questCount, player.bellQuest, player.laboratory)
        if (saveAttributes(player.id, player.attributes) == 0) insertAttributes(player.id, player.attributes)
        if (saveSkills(player.id, player.skills) == 0) insertSkills(player.id, player.skills)
        return player
    }

    private fun saveAttributes(id: Long, a: PlayerAttributes): Int = named.update(
        "UPDATE player_attributes SET ${ATTR_COLS.joinToString(", ") { "$it = :$it" }} WHERE id = :id",
        attrParams(id, a),
    )

    private fun insertAttributes(id: Long, a: PlayerAttributes) {
        named.update(
            "INSERT INTO player_attributes (id, ${ATTR_COLS.joinToString(", ")}) VALUES (:id, ${ATTR_COLS.joinToString(", ") { ":$it" }})",
            attrParams(id, a),
        )
    }

    private fun saveSkills(id: Long, s: PlayerSkills): Int = named.update(
        "UPDATE player_skills SET ${SKILL_COLS.joinToString(", ") { "$it = :$it" }} WHERE id = :id",
        skillParams(id, s),
    )

    private fun insertSkills(id: Long, s: PlayerSkills) {
        named.update(
            "INSERT INTO player_skills (id, ${SKILL_COLS.joinToString(", ")}) VALUES (:id, ${SKILL_COLS.joinToString(", ") { ":$it" }})",
            skillParams(id, s),
        )
    }

    private fun attrParams(id: Long, a: PlayerAttributes) = MapSqlParameterSource().apply {
        addValue("id", id)
        ATTR_COLS.zip(attrValues(a)).forEach { (col, value) -> addValue(col, value) }
    }

    private fun skillParams(id: Long, s: PlayerSkills) = MapSqlParameterSource().apply {
        addValue("id", id)
        SKILL_COLS.zip(skillValues(s)).forEach { (col, value) -> addValue(col, value) }
    }

    override fun saveCityPosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int = named.update(
        "UPDATE players SET city_x = :x, city_y = :y, city_z = :z, city_yaw = :yaw WHERE id = :id",
        MapSqlParameterSource()
            .addValue("id", id).addValue("x", x).addValue("y", y).addValue("z", z).addValue("yaw", yaw),
    )

    override fun savePosition(id: Long, x: Float, y: Float, z: Float, yaw: Float): Int = named.update(
        "UPDATE player_position SET x = :x, y = :y, z = :z, yaw = :yaw WHERE player_id = :id",
        MapSqlParameterSource()
            .addValue("id", id).addValue("x", x).addValue("y", y).addValue("z", z).addValue("yaw", yaw),
    )

    override fun saveSession(id: Long, token: String, expiresAt: Instant, lastLogin: ZonedDateTime): Int = named.update(
        "UPDATE player_session SET session_token = :token, session_expires_at = :expiresAt, last_login = :lastLogin WHERE player_id = :id",
        MapSqlParameterSource()
            .addValue("id", id)
            .addValue("token", token)
            .addValue("expiresAt", Timestamp.from(expiresAt))
            .addValue("lastLogin", Timestamp.from(lastLogin.toInstant())),
    )

    override fun clearSession(token: String): Int = named.update(
        "UPDATE player_session SET session_token = NULL, session_expires_at = NULL WHERE session_token = :token",
        MapSqlParameterSource("token", token),
    )

    override fun updateWallet(id: Long, gold: Int): Int = named.update(
        "UPDATE player_wallet SET gold = :gold WHERE player_id = :id",
        MapSqlParameterSource("id", id).addValue("gold", gold),
    )

    override fun updateVitals(id: Long, hp: Int): Int = named.update(
        "UPDATE player_vitals SET hp = :hp WHERE player_id = :id",
        MapSqlParameterSource("id", id).addValue("hp", hp),
    )

    override fun updateWounds(
        id: Long, legWound: Float, armWound: Float, legBleed: Float, armBleed: Float,
        legBleedRate: Float, armBleedRate: Float,
    ): Int = named.update(
        """
        UPDATE player_wounds SET leg_wound = :legWound, arm_wound = :armWound, leg_bleed = :legBleed,
            arm_bleed = :armBleed, leg_bleed_rate = :legBleedRate, arm_bleed_rate = :armBleedRate
        WHERE player_id = :id
        """.trimIndent(),
        MapSqlParameterSource("id", id)
            .addValue("legWound", legWound).addValue("armWound", armWound)
            .addValue("legBleed", legBleed).addValue("armBleed", armBleed)
            .addValue("legBleedRate", legBleedRate).addValue("armBleedRate", armBleedRate),
    )

    override fun updateProgressValues(id: Long, xp: Int, level: Int): Int = named.update(
        "UPDATE player_progress SET xp = :xp, level = :level WHERE player_id = :id",
        MapSqlParameterSource("id", id).addValue("xp", xp).addValue("level", level),
    )

    override fun updateQuestState(id: Long, questStep: Int, questCount: Int, bellQuest: Int, laboratory: Int): Int =
        named.update(
            "UPDATE player_quest_state SET quest_step = :questStep, quest_count = :questCount, bell_quest = :bellQuest, laboratory = :laboratory WHERE player_id = :id",
            MapSqlParameterSource("id", id)
                .addValue("questStep", questStep).addValue("questCount", questCount)
                .addValue("bellQuest", bellQuest).addValue("laboratory", laboratory),
        )

    override fun saveOutfitPresets(playerId: Long, wardrobeCode: Int): Int {
        val wardrobe = game.shared.Wardrobe(wardrobeCode)
        var written = 0
        for (outfit in listOf(game.shared.Outfit.DAILY, game.shared.Outfit.STEALTH)) {
            val view = wardrobe.select(outfit)
            written += upsertPreset(playerId, outfit.name, view, wardrobe.outfit == outfit)
        }
        return written
    }

    private fun upsertPreset(playerId: Long, outfitName: String, view: game.shared.Wardrobe, active: Boolean): Int {
        val params = MapSqlParameterSource("pid", playerId).addValue("outfit", outfitName).addValue("active", active)
        SLOT_NAMES.forEachIndexed { idx, col -> params.addValue(col, view.wearing(game.shared.WearSlot.entries[idx])) }
        val setSql = SLOT_NAMES.joinToString(", ") { "$it = :$it" } + ", is_active = :active"
        val updated = named.update("UPDATE player_outfit_preset SET $setSql WHERE player_id = :pid AND outfit = :outfit", params)
        if (updated > 0) return updated
        val cols = SLOT_NAMES.joinToString(", ") + ", is_active"
        val vals = SLOT_NAMES.joinToString(", ") { ":$it" } + ", :active"
        return named.update("INSERT INTO player_outfit_preset (player_id, outfit, $cols) VALUES (:pid, :outfit, $vals)", params)
    }

    private fun wardrobeFromPresets(r: java.sql.ResultSet): game.shared.Wardrobe {
        var dBits = 0
        var sBits = 0
        SLOT_NAMES.forEachIndexed { idx, col ->
            if (!r.getBoolean("d_$col")) dBits = dBits or (1 shl idx)
            if (!r.getBoolean("s_$col")) sBits = sBits or (1 shl idx)
        }
        val sel = if (r.getBoolean("s_active")) 2 else 0
        return game.shared.Wardrobe(sel or (dBits shl 2) or (sBits shl 20))
    }

    override fun saveEquipment(playerId: Long, equipment: game.shared.PlayerEquipment): Int = named.update(
        """
        UPDATE player_equipment SET
            melee_id = :meleeId, pistol_id = :pistolId, head_id = :headId, shoulders_id = :shouldersId,
            padding_id = :paddingId, chest_id = :chestId, wrists_id = :wristsId, hands_id = :handsId,
            legs_id = :legsId, shins_id = :shinsId, feet_id = :feetId
        WHERE player_id = :playerId
        """.trimIndent(),
        MapSqlParameterSource("playerId", playerId)
            .addValue("meleeId", equipment.meleeId).addValue("pistolId", equipment.pistolId)
            .addValue("headId", equipment.headId).addValue("shouldersId", equipment.shouldersId)
            .addValue("paddingId", equipment.paddingId).addValue("chestId", equipment.chestId)
            .addValue("wristsId", equipment.wristsId).addValue("handsId", equipment.handsId)
            .addValue("legsId", equipment.legsId).addValue("shinsId", equipment.shinsId)
            .addValue("feetId", equipment.feetId),
    )

    private fun insertPersonalItem(playerId: Long, type: String, durability: Int, loaded: Boolean?): Long {
        val itemId = named.queryForObject(
            "SELECT id FROM items WHERE type = :type ORDER BY id LIMIT 1",
            MapSqlParameterSource("type", type),
            Long::class.java,
        ) ?: error("Missing catalog item $type")
        val keyHolder = GeneratedKeyHolder()
        named.update(
            "INSERT INTO inventory (player_id, item_id, quantity, durability, loaded) VALUES (:pid, :itemId, 1, :dur, :loaded)",
            MapSqlParameterSource("pid", playerId).addValue("itemId", itemId).addValue("dur", durability).addValue("loaded", loaded),
            keyHolder,
            arrayOf("id"),
        )
        return checkNotNull(keyHolder.key?.toLong()) { "Generated inventory id is null" }
    }

    override fun updateAttributes(id: Long, attributes: PlayerAttributes): Int = saveAttributes(id, attributes)

    override fun updateSkills(id: Long, skills: PlayerSkills): Int = saveSkills(id, skills)

    private val sessionMapper = RowMapper { r, _ ->
        SessionState(
            playerId = r.getLong("player_id"),
            sessionToken = r.getString("session_token"),
            sessionExpiresAt = r.getTimestamp("session_expires_at")?.toInstant(),
            lastLogin = r.getTimestamp("last_login")?.let { ZonedDateTime.ofInstant(it.toInstant(), ZoneOffset.UTC) },
            displayName = r.getString("display_name"),
            passwordHash = r.getString("password_hash"),
        )
    }

    private val playerMapper = RowMapper { r, _ ->
        val av = ATTR_COLS.map { r.getInt(it) }
        val sv = SKILL_COLS.map { r.getInt(it) }
        fun optLong(col: String): Long? = r.getObject(col)?.let { (it as Number).toLong() }
        fun optFloat(col: String): Float? = r.getObject(col)?.let { (it as Number).toFloat() }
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
            attributes = PlayerAttributes(av[0], av[1], av[2], av[3], av[4], av[5], av[6], av[7], av[8]),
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
            wardrobe = wardrobeFromPresets(r).code,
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
            cityX = optFloat("city_x"), cityY = optFloat("city_y"), cityZ = optFloat("city_z"), cityYaw = optFloat("city_yaw"),
            equipment = game.shared.PlayerEquipment(
                meleeId = optLong("melee_id"), pistolId = optLong("pistol_id"), headId = optLong("head_id"),
                shouldersId = optLong("shoulders_id"), paddingId = optLong("padding_id"), chestId = optLong("chest_id"),
                wristsId = optLong("wrists_id"), handsId = optLong("hands_id"), legsId = optLong("legs_id"),
                shinsId = optLong("shins_id"), feetId = optLong("feet_id"),
            ),
        )
    }

    private companion object {
        const val SESSION_SELECT =
            "SELECT s.player_id, s.session_token, s.session_expires_at, s.last_login, p.display_name, p.password_hash " +
                "FROM player_session s JOIN players p ON p.id = s.player_id"

        val ATTR_COLS = listOf(
            "strength", "dexterity", "intellect", "arcane_knowledge", "enlightenment", "charisma",
            "read_books", "conscience", "righteousness",
        )
        val SLOT_NAMES = listOf(
            "head_worn", "shoulders_worn", "padding_worn", "chest_worn", "wrists_worn",
            "hands_worn", "legs_worn", "shins_worn", "feet_worn",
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
