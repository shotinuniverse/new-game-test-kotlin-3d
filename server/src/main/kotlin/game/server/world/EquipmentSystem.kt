package game.server.world

import game.server.GameClock
import game.server.GameWorld.Outcome
import game.server.WorldPersistence
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.shared.Flintlock
import game.shared.GameItems
import game.shared.Weapon
import game.shared.WorldSnapshot

/** Надевание и снятие экземпляров оружия и проверка владения на сервере. */
internal class EquipmentSystem(
    private val presence: PlayerPresence,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val persistence: WorldPersistence,
    private val snapshot: (Long) -> WorldSnapshot,
    private val currentClock: () -> GameClock,
) {
    private val clock get() = currentClock()

    private fun equippedMelee(player: SimPlayer): SimItem? {
        val id = player.equipment.meleeId ?: return null
        return inventories[player.id].orEmpty().firstOrNull { it.id == id && GameItems.isMeleeWeapon(it.type) }
    }

    private fun equippedPistol(player: SimPlayer): SimItem? {
        val id = player.equipment.pistolId ?: return null
        return inventories[player.id].orEmpty().firstOrNull { it.id == id && it.type == GameItems.PISTOL }
    }

    /** Старая команда выбора руки: берёт надетый экземпляр либо поднимает свой из рюкзака, без владения — отказ. */
    fun equipHand(playerId: Long, hand: Weapon): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        when (hand) {
            Weapon.HOLSTERED -> switchHand(player, Weapon.HOLSTERED)
            Weapon.SWORD -> {
                val item = equippedMelee(player) ?: inventories[playerId].orEmpty()
                    .filter { it.id > 0L && GameItems.isMeleeWeapon(it.type) }
                    .maxByOrNull { it.durability }
                    ?: return Outcome.Refused("Нет ближнего оружия")
                linkMelee(player, item)
                switchHand(player, Weapon.SWORD)
            }
            Weapon.PISTOL -> {
                val item = equippedPistol(player) ?: inventories[playerId].orEmpty()
                    .filter { it.id > 0L && it.type == GameItems.PISTOL }
                    .maxByOrNull { it.durability }
                    ?: return Outcome.Refused("Нет пистолета")
                linkPistol(player, item)
                switchHand(player, Weapon.PISTOL)
            }
        }
        return Outcome.Ok(snapshot(playerId))
    }

    fun equipItem(playerId: Long, invId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (invId == 0L) {
            if (player.equipment.meleeId != null) {
                player.equipment = player.equipment.copy(meleeId = null)
                persistence.markEquipment(playerId)
            }
            player.reloadAt = null
            player.reloadPistolInvId = null
            player.resetSwordSwing()
            player.weapon = Weapon.HOLSTERED
            player.guardAt = null
            player.guard.update(false, clock.nanoTime())
            return Outcome.Ok(snapshot(playerId))
        }
        val item = inventories[playerId]?.firstOrNull { it.id == invId }
            ?: return Outcome.Refused("Нет такого предмета")
        if (item.id <= 0L) return Outcome.Refused("Предмет ещё не сохранён")
        val wearSlot = GameItems.wearSlotOf(item.type)
        when {
            wearSlot != null -> {
                if (player.equipment.hasInstance(invId)) return Outcome.Refused("Этот предмет уже надет")
                player.equipment = player.equipment.withSlot(wearSlot, item.id)
                persistence.markEquipment(playerId)
            }
            GameItems.isMeleeWeapon(item.type) -> {
                linkMelee(player, item)
                switchHand(player, Weapon.SWORD)
            }
            item.type == GameItems.PISTOL -> {
                linkPistol(player, item)
                switchHand(player, Weapon.PISTOL)
            }
            else -> return Outcome.Refused("Этот предмет нельзя экипировать")
        }
        return Outcome.Ok(snapshot(playerId))
    }

    private fun linkMelee(player: SimPlayer, item: SimItem) {
        if (player.equipment.meleeId != item.id) {
            player.equipment = player.equipment.copy(meleeId = item.id)
            persistence.markEquipment(player.id)
        }
        player.meleeType = item.type
        player.swordDurability = item.durability
    }

    private fun linkPistol(player: SimPlayer, item: SimItem) {
        if (player.equipment.pistolId != item.id) {
            player.equipment = player.equipment.copy(pistolId = item.id)
            player.reloadAt = null
            player.reloadPistolInvId = null
            persistence.markEquipment(player.id)
        }
        player.pistolDurability = item.durability
        player.pistolLoaded = item.loaded
    }

    private fun switchHand(player: SimPlayer, hand: Weapon) {
        val changed = player.weapon != hand
        player.resetSwordSwing()
        player.weapon = hand
        if (changed) {
            player.weaponReadyAt = clock.nanoTime() + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
            player.reloadAt = null
            player.reloadPistolInvId = null
        }
        player.guardAt = null
        player.guard.update(false, clock.nanoTime())
        player.counterAt = null
    }
}
