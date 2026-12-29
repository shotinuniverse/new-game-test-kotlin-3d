package game.server.world

import game.server.GameWorld.Outcome
import game.server.WorldPersistence
import game.server.entities.Player
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.shared.CombatKind
import game.shared.Durability
import game.shared.GameItems
import game.shared.SkillBook
import game.shared.WorldSnapshot
import game.shared.WoundRules

internal class InventorySystem(
    private val progressSystem: PlayerProgressSystem,
    private val events: CombatEventSystem,
    private val presence: PlayerPresence,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val snapshot: (Long) -> WorldSnapshot,
    private val persistence: WorldPersistence,
) {
    fun itemBonuses(playerId: Long) =
        GameItems.bonusOfInstances(inventories[playerId].orEmpty().filter { it.type == GameItems.RING }.map { it.type to it.durability })

    fun equippedMeleeItem(playerId: Long): SimItem? {
        val player = presence.activePlayer(playerId) ?: return null
        val id = player.equipment.meleeId ?: return null
        return inventories[playerId].orEmpty().firstOrNull { it.id == id }
    }

    fun equippedPistolItem(playerId: Long): SimItem? {
        val player = presence.activePlayer(playerId) ?: return null
        val id = player.equipment.pistolId ?: return null
        return inventories[playerId].orEmpty().firstOrNull { it.id == id }
    }

    /** Изнашивается только выбранный клинок в руке; запасные мечи из рюкзака не трогаются. */
    fun wearSword(player: SimPlayer, fixedInvId: Long? = player.equipment.meleeId) {
        val id = fixedInvId ?: player.equipment.meleeId ?: return
        val item = inventories[player.id].orEmpty().firstOrNull { it.id == id } ?: return
        val next = Durability.wear(item.durability, Durability.SWORD_HIT_WEAR)
        item.durability = next
        player.swordDurability = next
        persistence.markInventoryUpdate(player.id, item)
    }

    /** Использовать расходник (зелье) и сохранить восстановленное здоровье. */
    fun use(playerId: Long, invId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        SkillBook.forItem(item.type)?.let { book ->
            val studied = player.progress.read(book) ?: return Outcome.Refused("Эта книга уже прочитана")
            persistence.queueInventoryDelete(playerId, item)
            progressSystem.saveProgress(player.copy(progress = studied))
            player.progress = studied
            inventories[playerId]?.remove(item)
            return Outcome.Ok(snapshot(playerId))
        }
        if (!GameItems.isConsumable(item.type)) return Outcome.Refused("Item is not consumable")
        if (GameItems.treatsWounds(item.type) && !player.wounds.afflicted)
            return Outcome.Refused("Перевязывать нечего")

        takeItem(playerId, invId)
        if (GameItems.treatsWounds(item.type)) {
            player.wounds = WoundRules.treat(player.wounds, player.progress)
            player.bleedCarry = 0f
            progressSystem.saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        val amount = minOf(player.maxHp - player.hp, GameItems.statsOf(item.type).heal)
        player.hp += amount
        if (amount > 0) events.record(player, CombatKind.HEAL, amount)
        progressSystem.saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Выбросить предмет — без возврата золота. */
    fun drop(playerId: Long, invId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        takeItem(playerId, invId) ?: return Outcome.Refused("No such item")

        progressSystem.updateMaxHp(player)
        progressSystem.saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Убирает предмет из инвентаря игрока (из базы и из памяти); null, если такого у него нет. */
    fun takeItem(playerId: Long, invId: Long): SimItem? {
        val items = inventories[playerId] ?: return null
        val item = items.find { it.id == invId } ?: return null
        val player = presence.activePlayer(playerId)
        if (player != null) {
            var eq = player.equipment
            if (eq.meleeId == invId) {
                eq = eq.copy(meleeId = null)
                if (player.weapon == game.shared.Weapon.SWORD) player.weapon = game.shared.Weapon.HOLSTERED
            }
            if (eq.pistolId == invId) {
                eq = eq.copy(pistolId = null)
                if (player.weapon == game.shared.Weapon.PISTOL) player.weapon = game.shared.Weapon.HOLSTERED
            }
            if (player.reloadPistolInvId == invId) {
                player.reloadAt = null
                player.reloadPistolInvId = null
            }
            if (eq != player.equipment) {
                player.equipment = eq
                persistence.markEquipment(playerId)
            }
        }
        persistence.queueInventoryDelete(playerId, item)
        items.remove(item)
        return item
    }

    fun ammo(id: Long) = inventories[id]?.firstOrNull { it.type == GameItems.PISTOL_AMMO }
}
