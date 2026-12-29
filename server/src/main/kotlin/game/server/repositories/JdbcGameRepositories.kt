package game.server.repositories

import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.MovementLog
import game.server.entities.PurchaseRequest
import game.server.entities.PurchaseRequestKey
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.ZoneOffset
import java.time.ZonedDateTime

@Repository
class JdbcItemRepository(private val jdbc: JdbcTemplate) : ItemRepository {
    override fun findAll(): List<Item> = jdbc.query(
        "SELECT id, name, type, description, stats_json, price, created_at FROM items ORDER BY id",
        RowMapper { r, _ ->
            Item(
                id = r.getLong("id"),
                name = r.getString("name"),
                type = r.getString("type"),
                description = r.getString("description"),
                statsJson = r.getString("stats_json") ?: "{}",
                price = r.getInt("price"),
                createdAt = ZonedDateTime.ofInstant(r.getTimestamp("created_at").toInstant(), ZoneOffset.UTC),
            )
        },
    )
}

@Repository
class JdbcPurchaseRequestRepository(jdbc: JdbcTemplate) : PurchaseRequestRepository {
    private val named = NamedParameterJdbcTemplate(jdbc)

    override fun existsById(key: PurchaseRequestKey): Boolean =
        (named.queryForObject(
            "SELECT COUNT(*) FROM purchase_requests WHERE player_id = :playerId AND request_key = :requestKey",
            MapSqlParameterSource("playerId", key.playerId).addValue("requestKey", key.requestKey),
            Long::class.java,
        ) ?: 0L) > 0L

    override fun save(request: PurchaseRequest): PurchaseRequest {
        named.update(
            "INSERT INTO purchase_requests (player_id, request_key, item_id) VALUES (:playerId, :requestKey, :itemId)",
            MapSqlParameterSource()
                .addValue("playerId", request.id.playerId)
                .addValue("requestKey", request.id.requestKey)
                .addValue("itemId", request.itemId),
        )
        return request
    }
}

@Repository
class JdbcInventoryRepository(jdbc: JdbcTemplate) : InventoryRepository {
    private val named = NamedParameterJdbcTemplate(jdbc)
    private val mapper = RowMapper { r, _ ->
        Inventory(
            id = r.getLong("id"),
            playerId = r.getLong("player_id"),
            itemId = r.getLong("item_id"),
            quantity = r.getInt("quantity"),
            slot = r.getObject("slot")?.let { (it as Number).toInt() },
            durability = r.getInt("durability"),
            loaded = r.getObject("loaded") as Boolean?,
            itemType = r.getString("item_type"),
            obtainedAt = ZonedDateTime.ofInstant(r.getTimestamp("obtained_at").toInstant(), ZoneOffset.UTC),
        )
    }

    override fun findByPlayerId(playerId: Long): List<Inventory> = named.query(
        "SELECT i.id, i.player_id, i.item_id, i.quantity, i.slot, i.durability, i.loaded, i.obtained_at, it.type AS item_type FROM inventory i JOIN items it ON it.id = i.item_id WHERE i.player_id = :playerId ORDER BY i.id",
        MapSqlParameterSource("playerId", playerId),
        mapper,
    )

    override fun save(inventory: Inventory): Inventory {
        val keyHolder = GeneratedKeyHolder()
        named.update(
            "INSERT INTO inventory (player_id, item_id, quantity, slot, durability, loaded) VALUES (:playerId, :itemId, :quantity, :slot, :durability, :loaded)",
            MapSqlParameterSource()
                .addValue("playerId", inventory.playerId)
                .addValue("itemId", inventory.itemId)
                .addValue("quantity", inventory.quantity)
                .addValue("slot", inventory.slot)
                .addValue("durability", inventory.durability)
                .addValue("loaded", inventory.loaded),
            keyHolder,
            arrayOf("id"),
        )
        return inventory.copy(id = checkNotNull(keyHolder.key?.toLong()) { "Generated inventory id is null" })
    }

    override fun updateWeaponState(id: Long, durability: Int, loaded: Boolean?): Int = named.update(
        "UPDATE inventory SET durability = :durability, loaded = :loaded WHERE id = :id",
        MapSqlParameterSource("id", id).addValue("durability", durability).addValue("loaded", loaded),
    )

    override fun deleteById(id: Long) {
        named.update("DELETE FROM inventory WHERE id = :id", MapSqlParameterSource("id", id))
    }
}

@Repository
class JdbcMovementLogRepository(private val jdbc: JdbcTemplate) : MovementLogRepository {
    override fun save(movementLog: MovementLog): MovementLog {
        jdbc.update(
            "INSERT INTO movement_logs (player_id, x, y, z, yaw) VALUES (?, ?, ?, ?, ?)",
            movementLog.playerId, movementLog.x, movementLog.y, movementLog.z, movementLog.yaw,
        )
        return movementLog
    }

    override fun deleteByCreatedAtBefore(dateTime: ZonedDateTime): Int =
        jdbc.update("DELETE FROM movement_logs WHERE created_at < ?", Timestamp.from(dateTime.toInstant()))
}
