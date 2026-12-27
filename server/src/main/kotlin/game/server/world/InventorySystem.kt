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
        GameItems.bonusOfInstances(inventories[playerId].orEmpty().map { it.type to it.durability })

    private fun activeSwordItem(playerId: Long): SimItem? =
        inventories[playerId].orEmpty()
            .filter { it.type == GameItems.SWORD }
            .maxWithOrNull(compareBy<SimItem> { it.durability }.thenByDescending { it.id })

    /** Износ клинка после удара или принятого блока: свой клинок и лучший запасной из рюкзака. */
    fun wearSword(player: SimPlayer) {
        player.swordDurability = Durability.wear(player.swordDurability, Durability.SWORD_HIT_WEAR)
        activeSwordItem(player.id)?.let { item ->
            val next = Durability.wear(item.durability, Durability.SWORD_HIT_WEAR)
            if (next != item.durability) {
                item.durability = next
                persistence.markInventoryUpdate(player.id, item)
            }
        }
        progressSystem.saveProgress(player)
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
        persistence.queueInventoryDelete(playerId, item)
        items.remove(item)
        return item
    }

    fun ammo(id: Long) = inventories[id]?.firstOrNull { it.type == GameItems.PISTOL_AMMO }
}
