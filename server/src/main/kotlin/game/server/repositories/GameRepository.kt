package game.server.repositories

import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.MovementLog
import game.server.entities.PurchaseRequest
import game.server.entities.PurchaseRequestKey
import java.time.ZonedDateTime

interface ItemRepository {
    fun findAll(): List<Item>
}

interface PurchaseRequestRepository {
    fun existsById(key: PurchaseRequestKey): Boolean
    fun save(request: PurchaseRequest): PurchaseRequest
}

interface InventoryRepository {
    fun findByPlayerId(playerId: Long): List<Inventory>
    fun save(inventory: Inventory): Inventory
    fun updateWeaponState(id: Long, durability: Int, loaded: Boolean?): Int
    fun deleteById(id: Long)
}

interface MovementLogRepository {
    fun save(movementLog: MovementLog): MovementLog
    fun deleteByCreatedAtBefore(dateTime: ZonedDateTime): Int
}
