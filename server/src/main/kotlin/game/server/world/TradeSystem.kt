package game.server.world

import game.server.GameWorld.Outcome
import game.server.WorldPersistence
import game.server.entities.Player
import game.server.entities.PurchaseRequestKey
import game.server.repositories.PurchaseRequestRepository
import game.server.world.entities.SimItem
import game.shared.Durability
import game.shared.GameItems
import game.shared.Weapon
import game.shared.WorldSnapshot

internal class TradeSystem(
    private val progressSystem: PlayerProgressSystem,
    private val inventory: InventorySystem,
    private val presence: PlayerPresence,
    private val catalog: ShopCatalog,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val snapshot: (Long) -> WorldSnapshot,
    private val purchaseRepo: PurchaseRequestRepository,
    private val persistence: WorldPersistence,
    private val lock: Any,
) {
    private val purchaseRequestLocks = Array(256) { Any() }

    /** Повторы одного ключа проходят проверку БД и применение последовательно. */
    fun <T> withPurchaseReplay(playerId: Long, requestKey: String, apply: (Boolean) -> T): T {
        val key = PurchaseRequestKey(playerId, requestKey)
        val requestLock = purchaseRequestLocks[Math.floorMod(key.hashCode(), purchaseRequestLocks.size)]
        return synchronized(requestLock) { apply(purchaseRecorded(key)) }
    }

    private fun purchaseRecorded(key: PurchaseRequestKey): Boolean {
        if (synchronized(lock) { persistence.knowsPurchase(key) }) return true
        return purchaseRepo.existsById(key)
    }

    /** Купить товар у торговца: золото списывается, предмет кладётся в инвентарь (и в базу). */
    fun buy(playerId: Long, itemId: Long, requestKey: String? = null): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        val key = requestKey?.let { PurchaseRequestKey(playerId, it) }
        if (key != null && (persistence.knowsPurchase(key))) {
            return Outcome.Ok(snapshot(playerId))
        }
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = catalog.shopItems().find { it.id == itemId } ?: return Outcome.Refused("Unknown item")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        if (player.gold < item.price) return Outcome.Refused("Not enough gold")

        val row = persistence.queueItem(playerId, item.id, item.type)
        inventories.getOrPut(playerId) { mutableListOf() } += row
        player.gold -= item.price
        val previousMaxHp = player.maxHp
        progressSystem.updateMaxHp(player)
        player.hp += player.maxHp - previousMaxHp
        progressSystem.saveProgress(player)
        if (key != null) {
            persistence.queuePurchase(key, item.id)
        }
        return Outcome.Ok(snapshot(playerId))
    }

    /** Продать предмет торговцу: цена зависит от прочности конкретного экземпляра. */
    fun sell(playerId: Long, invId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        val item = inventory.takeItem(playerId, invId) ?: return Outcome.Refused("No such item")

        val basePrice = catalog.shopItems().find { it.id == item.itemId }?.price ?: 0
        val durability = if (GameItems.isWeapon(item.type)) item.durability else Durability.MAX
        player.gold += Durability.sellPrice(basePrice, durability)
        progressSystem.updateMaxHp(player)
        progressSystem.saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /**
     * Ремонт у мастера: торговец чинит конкретный экземпляр из рюкзака или
     * собственное оружие героя. Цена растёт с недостающей прочностью.
     */
    fun repair(playerId: Long, invId: Long? = null, weapon: Weapon? = null): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Мастер слишком далеко")
        if (weapon != null) {
            val equipped = when (weapon) {
                Weapon.SWORD -> inventory.equippedMeleeItem(playerId)
                Weapon.PISTOL -> inventory.equippedPistolItem(playerId)
                Weapon.HOLSTERED -> null
            }
            if (equipped != null) {
                if (equipped.durability >= Durability.MAX) return Outcome.Refused("Оружие уже исправно")
                val basePrice = if (weapon == Weapon.SWORD) Durability.BASE_SWORD_PRICE else Durability.BASE_PISTOL_PRICE
                val cost = Durability.repairCost(equipped.durability, basePrice)
                if (player.gold < cost) return Outcome.Refused("Не хватает золота")
                player.gold -= cost
                equipped.durability = Durability.MAX
                if (weapon == Weapon.SWORD) player.swordDurability = Durability.MAX else player.pistolDurability = Durability.MAX
                persistence.markInventoryUpdate(playerId, equipped)
                progressSystem.saveProgress(player)
                return Outcome.Ok(snapshot(playerId))
            }
            val current = when (weapon) {
                Weapon.SWORD -> player.swordDurability
                Weapon.PISTOL -> player.pistolDurability
                Weapon.HOLSTERED -> return Outcome.Refused("Неизвестное оружие")
            }
            if (current >= Durability.MAX) return Outcome.Refused("Оружие уже исправно")
            val basePrice = if (weapon == Weapon.SWORD) Durability.BASE_SWORD_PRICE else Durability.BASE_PISTOL_PRICE
            val cost = Durability.repairCost(current, basePrice)
            if (player.gold < cost) return Outcome.Refused("Не хватает золота")
            player.gold -= cost
            when (weapon) {
                Weapon.SWORD -> player.swordDurability = Durability.MAX
                Weapon.PISTOL -> player.pistolDurability = Durability.MAX
                Weapon.HOLSTERED -> Unit
            }
            progressSystem.saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        if (!GameItems.isWeapon(item.type)) return Outcome.Refused("Это не оружие")
        if (item.durability >= Durability.MAX) return Outcome.Refused("Оружие уже исправно")
        val basePrice = catalog.shopItems().find { it.id == item.itemId }?.price ?: 0
        val cost = Durability.repairCost(item.durability, basePrice)
        if (cost <= 0) return Outcome.Refused("Ремонт недоступен")
        if (player.gold < cost) return Outcome.Refused("Не хватает золота")
        player.gold -= cost
        item.durability = Durability.MAX
        if (player.equipment.meleeId == item.id) player.swordDurability = Durability.MAX
        if (player.equipment.pistolId == item.id) player.pistolDurability = Durability.MAX
        persistence.markInventoryUpdate(playerId, item)
        progressSystem.saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }
}
